package com.pactorratt.alpha.app;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Enumeration;
import java.util.Optional;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

/**
 * Packaged build identity, from {@code version.properties} at build time. Maven filters
 * {@code build-info.properties}, and the shaded jar's manifest carries {@code PactorRATT-Version}
 * and, for an experimental build, {@code PactorRATT-Experimental-Id}. The resource is read first and
 * the manifest second; a blank value counts as none.
 *
 * <p>The shown form is the experimental ID when there is one, and otherwise the version as it is:
 * {@code 0.0.116}, never {@code v0.0.116} or {@code b116}. It is what the titles, the startup
 * warning, the About dialog, {@code PactorRATT.status}, and {@code startup-error.log} show. An
 * unpackaged run, as from the IDE, has neither and shows {@code dev}.
 */
public final class BuildInfo {

    /** Shown in place of a build when this is not a packaged jar. */
    public static final String DEV = "dev";

    private BuildInfo() {
    }

    /** {@code major.minor.patch}, such as {@code 0.0.116}, or empty when this is not a packaged jar. */
    public static Optional<String> version() {
        return Optional.ofNullable(read("version", "PactorRATT-Version"));
    }

    /** The ID an experimental build is published under, or empty for a regular build. */
    public static Optional<String> experimentalId() {
        return Optional.ofNullable(read("experimentalId", "PactorRATT-Experimental-Id"));
    }

    /** The build's shown form, or empty when PactorRATT doesn't know its build. */
    public static Optional<String> shownBuild() {
        return shownForm(version().orElse(null), experimentalId().orElse(null));
    }

    /** {@link #shownBuild()}, or {@code dev} when this is not a packaged jar. */
    public static String displayBuild() {
        return shownBuild().orElse(DEV);
    }

    /** The experimental ID when it isn't blank, else the version when it isn't blank, else empty. */
    static Optional<String> shownForm(String version, String experimentalId) {
        if (experimentalId != null && !experimentalId.isBlank()) {
            return Optional.of(experimentalId.trim());
        }
        if (version != null && !version.isBlank()) {
            return Optional.of(version.trim());
        }
        return Optional.empty();
    }

    /** Package timestamp, or a note when this is not a packaged jar. */
    public static String buildTime() {
        String value = read("buildTime", "Build-Time");
        return value != null ? value : "unknown (not a packaged jar)";
    }

    /** Title fragment, including the leading space: {@code " 0.0.116"} or {@code " dev"}. */
    public static String titleTag() {
        return " " + displayBuild();
    }

    private static String read(String resourceKey, String manifestKey) {
        String fromResource = readBuildInfoProperty(resourceKey);
        if (fromResource != null) {
            return fromResource;
        }
        return readManifestValue(manifestKey);
    }

    private static boolean usable(String value) {
        return value != null && !value.isBlank() && !value.contains("${");
    }

    private static String readBuildInfoProperty(String key) {
        try (InputStream in = BuildInfo.class.getResourceAsStream("/build-info.properties")) {
            if (in == null) {
                return null;
            }
            java.util.Properties props = new java.util.Properties();
            props.load(in);
            String value = props.getProperty(key);
            return usable(value) ? value.trim() : null;
        } catch (IOException ignored) {
            return null;
        }
    }

    private static String readManifestValue(String key) {
        try {
            Enumeration<URL> resources = BuildInfo.class.getClassLoader()
                    .getResources("META-INF/MANIFEST.MF");
            while (resources.hasMoreElements()) {
                URL url = resources.nextElement();
                try (InputStream in = url.openStream()) {
                    Manifest mf = new Manifest(in);
                    Attributes attrs = mf.getMainAttributes();
                    // Prefer our shaded app jar (has Main-Class).
                    String mainClass = attrs.getValue(Attributes.Name.MAIN_CLASS);
                    String value = attrs.getValue(key);
                    if (usable(value)
                            && mainClass != null
                            && mainClass.contains("PactorRattAlphaApp")) {
                        return value.trim();
                    }
                }
            }
            // Fallback: first manifest that has the key.
            resources = BuildInfo.class.getClassLoader()
                    .getResources("META-INF/MANIFEST.MF");
            while (resources.hasMoreElements()) {
                try (InputStream in = resources.nextElement().openStream()) {
                    String value = new Manifest(in).getMainAttributes().getValue(key);
                    if (usable(value)) {
                        return value.trim();
                    }
                }
            }
        } catch (IOException ignored) {
            // Fall through.
        }
        return null;
    }
}
