#!/usr/bin/env python3
"""Validate the Colab notebook structure and compile ordinary Python cells."""
from __future__ import annotations

import ast
import json
from pathlib import Path

NOTEBOOK = Path(__file__).with_name("Hafiza_Laboratuvari_Turkce_Retrieval.ipynb")
notebook = json.loads(NOTEBOOK.read_text(encoding="utf-8"))
if notebook.get("nbformat") != 4:
    raise SystemExit("Notebook must use nbformat 4")
if not notebook.get("cells"):
    raise SystemExit("Notebook has no cells")

compiled = 0
for index, cell in enumerate(notebook["cells"]):
    if cell.get("cell_type") != "code":
        continue
    source = "".join(cell.get("source", []))
    # IPython line magics such as %pip are Colab directives, not Python syntax.
    python_lines = [
        line for line in source.splitlines()
        if not line.lstrip().startswith(("%", "!"))
    ]
    code = "\n".join(python_lines)
    if code.strip():
        try:
            ast.parse(code, filename=f"{NOTEBOOK.name}:cell-{index}")
        except SyntaxError as exc:
            raise SystemExit(f"Invalid Python in notebook cell {index}: {exc}") from exc
        compiled += 1

if compiled < 5:
    raise SystemExit(f"Expected at least 5 Python code cells, found {compiled}")

print(json.dumps({
    "valid": True,
    "cells": len(notebook["cells"]),
    "python_cells_compiled": compiled,
    "notebook": NOTEBOOK.name,
}, ensure_ascii=False, indent=2))
