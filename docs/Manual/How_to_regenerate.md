# How to regenerate this manual

The manual is built only from files in this folder. The script does not change the rest of the PactorRATT tree.

1. Use Python 3.11 or newer. `python` must be on your PATH.
2. In this folder, run:

```
python build_manual.py
```

3. The script installs its Python packages into `docs\Manual\.vendor` when that folder is missing. It does not add a dependency to the project. You can delete `.vendor`; the next run creates it again.
4. Edit `PactorRATT_Operator_Manual.md`, then run the same command.
5. The script rewrites three files:

- `PactorRATT_Operator_Manual.pdf`
- `assets\cover-mark.png`
- `assets\signal-path.png`

`python build_manual.py --qa` also writes page previews into `_qa` in this folder. Those previews are for checking layout. They are not part of the manual. Delete `_qa` when you are finished looking.

## Quickstart

The quickstart is a separate document in this folder. Edit `PactorRATT_Quickstart.md`, then run:

```
python build_quickstart.py
```

The script writes `PactorRATT_Quickstart.pdf` and the quickstart figures in `assets\`. It does not change the operator manual, `cover-mark.png`, or `signal-path.png`.

## Quick starts for the PK and the SCS modems

These two are made from the files in `aero`, in another way. See [aero/README.md](aero/README.md).
