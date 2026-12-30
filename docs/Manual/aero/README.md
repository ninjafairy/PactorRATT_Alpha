# The two quick start guides, and the PK-900 test guide

`PactorRATT_Quickstart_PK.pdf` (PK-232 and PK-900) and `PactorRATT_Quickstart_SCS.pdf` (the SCS modems) come from the files in this folder:

| File | What it is |
|---|---|
| `quickstart.html` | The text of both. What is between `[[pk]]` and `[[/pk]]` is only in the first, and between `[[scs]]` and `[[/scs]]` only in the second |
| `pk900-test.html` | The text of `PactorRATT_Testing_PK-900.pdf`, for volunteers with a PK-900. It is the PK-900 part of [Testing_A_New_Modem.md](../../Testing_A_New_Modem.md), so change both |
| `aero.css` | The look |
| `build_aero_quickstarts.py` | Draws the skies and the diagrams, puts the pages together, and makes the PDFs |
| `pictures/` | The real windows, taken with simulated modems and the made-up callsigns N0AAA and N0BBB |

To make the PDFs again:

```
python build_aero_quickstarts.py
```

For only one of them, add `pk`, `scs` or `pk900`.

It needs Python 3.11 or newer and Google Chrome or Microsoft Edge, and nothing else. The version on the cover comes from `version.properties`.

The numbers on the pictures are placed by `PINS` in the script. If a window changes, take its picture again and check them.
