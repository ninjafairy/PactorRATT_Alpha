---
name: run
description: >-
  Launch PactorRATT_Alpha from the compiled classes.
  Use when the user invokes /run, or says run, launch, or start the app.
disable-model-invocation: true
---

# Run PactorRATT_Alpha

Launch immediately. Do not check for an existing copy or compile output.

From the project root, start this in the background and do not wait for it to exit:

```powershell
.\.tools\apache-maven-3.9.6\bin\mvn.cmd -q compiler:compile exec:java "-Dexec.mainClass=com.pactorratt.alpha.app.PactorRattAlphaApp"
```

Do not use `mvn package`: it runs the tests and rebuilds the jar, which a launch doesn't need. The version comes from `version.properties`, which no Maven run changes.

A copy already running from the project root holds `PactorRATT.lock` there, so a second launch shows "PactorRATT is already running from this folder." and exits.

Tell the user the app is launching.
