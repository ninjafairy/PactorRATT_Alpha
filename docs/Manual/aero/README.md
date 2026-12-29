# The two quick start guides

`PactorRATT_Quickstart_PK.pdf` (PK-232 and PK-900) and `PactorRATT_Quickstart_SCS.pdf` (the SCS modems) come from the files in this folder:

| File | What it is |
|---|---|
| `quickstart.html` | The text of both. What is between `[[pk]]` and `[[/pk]]` is only in the first, and between `[[scs]]` and `[[/scs]]` only in the second |
| `aero.css` | The look |
| `build_aero_quickstarts.py` | Draws the skies and the diagrams, puts the pages together, and makes the PDFs |
| `pictures/` | The real windows, taken with simulated modems and the made-up callsigns N0AAA and N0BBB |

To make the PDFs again:

```
python build_aero_quickstarts.py
```

It needs Python 3.11 or newer and Google Chrome or Microsoft Edge, and nothing else. The version on the cover comes from `version.properties`.

The numbers on the pictures of the FEC and ARQ windows are placed by `PINS` in the script. If a window changes, take its picture again and check them.
