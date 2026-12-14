"""Project Gutenberg plain-text downloads (cached by net.py)."""
from __future__ import annotations

import re

import net


def text(book_id: int) -> str | None:
    for url in (f"https://www.gutenberg.org/cache/epub/{book_id}/pg{book_id}.txt",
                f"https://www.gutenberg.org/files/{book_id}/{book_id}-0.txt",
                f"https://www.gutenberg.org/files/{book_id}/{book_id}.txt"):
        data = net.fetch(url, delay=2.0)
        if data:
            return data.decode("utf-8-sig", errors="replace").replace("\r\n", "\n")
    return None


def strip_boilerplate(t: str) -> str:
    """The text between the *** START ... *** and *** END ... *** lines (or the old Small Print)."""
    m = re.search(r"^\*\*\*\s*START OF.*?\*\*\*\s*$", t, flags=re.M | re.I)
    if m:
        t = t[m.end():]
    else:
        m = re.search(r"\*END\*THE SMALL PRINT!.*?$", t, flags=re.M)
        if m:
            t = t[m.end():]
    m = re.search(r"^\*\*\*\s*END OF.*$", t, flags=re.M | re.I) or re.search(r"^End of (the )?Project Gutenberg.*$", t, flags=re.M | re.I)
    if m:
        t = t[:m.start()]
    return t
