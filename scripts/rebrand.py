#!/usr/bin/env python3
import glob
import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

BRAND_FROM = "NewPipe"
BRAND_TO = "Resonate"

STRING_FILE_GLOBS = [
    "app/src/main/res/values*/strings.xml",
    "shared/src/commonMain/composeResources/values*/strings.xml",
]

NAME_PATTERN = re.compile(
    r"(?:(?<=\\n)|(?<![A-Za-z0-9_/.:@-]))(?<!Team )NewPipe(?![A-Z0-9_])(?! e\.V)(?! Extractor)"
)
COMMENT_PATTERN = re.compile(r"(<!--.*?-->)", re.DOTALL)

LITERAL_EDITS = [
    ("app/src/main/java/org/schabi/newpipe/fragments/BlankFragment.java",
     'setTitle("NewPipe");', 'setTitle("Resonate");'),
    ("app/src/main/java/org/schabi/newpipe/settings/tabs/Tab.java",
     'return "NewPipe";', 'return "Resonate";'),
    ("app/src/main/java/org/schabi/newpipe/MainActivity.java",
     '"NewPipe".length()', '"Resonate".length()'),
    ("app/src/main/java/org/schabi/newpipe/MainActivity.java",
     'default "NewPipe" (7 chars)', 'default "Resonate" (8 chars)'),
    ("app/src/main/java/org/schabi/newpipe/settings/NewPipeSettings.java",
     'new File(dir, "NewPipe")', 'new File(dir, "Resonate")'),
    ("shared/src/androidMain/kotlin/net/newpipe/app/platform/AndroidDownloadStorageActions.kt",
     'const val NEWPIPE_FOLDER = "NewPipe"', 'const val NEWPIPE_FOLDER = "Resonate"'),
    ("app/src/main/java/org/schabi/newpipe/settings/ComposeBackupRestoreHost.kt",
     '"NewPipeData-', '"ResonateData-'),
    ("app/src/main/java/org/schabi/newpipe/settings/BackupRestoreSettingsFragment.java",
     '"NewPipeData-"', '"ResonateData-"'),
]

REGEX_EDITS = [
    ("shared/src/commonMain/kotlin/net/newpipe/app/screen/about/LicensePage.kt",
     r'name = "NewPipe",(\s+)website = "https://newpipe\.net/"',
     r'name = "Resonate",\1website = "https://github.com/NumanArif/Resonate"'),
    ("shared/src/commonMain/kotlin/net/newpipe/app/screen/about/LicenseDialog.kt",
     r'name = "NewPipe",(\s+)website = "https://newpipe\.net/"',
     r'name = "Resonate",\1website = "https://github.com/NumanArif/Resonate"'),
]


def rebrand_strings(path):
    with open(path, encoding="utf-8") as handle:
        original = handle.read()
    parts = COMMENT_PATTERN.split(original)
    updated = "".join(
        part if part.startswith("<!--") else NAME_PATTERN.sub(BRAND_TO, part)
        for part in parts
    )
    if updated != original:
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(updated)
        return 1
    return 0


def main():
    changed = 0
    for pattern in STRING_FILE_GLOBS:
        for path in glob.glob(os.path.join(ROOT, pattern)):
            changed += rebrand_strings(path)
    for relative, old, new in LITERAL_EDITS:
        path = os.path.join(ROOT, relative)
        with open(path, encoding="utf-8") as handle:
            text = handle.read()
        if old in text:
            with open(path, "w", encoding="utf-8") as handle:
                handle.write(text.replace(old, new))
            changed += 1
    for relative, pattern, replacement in REGEX_EDITS:
        path = os.path.join(ROOT, relative)
        with open(path, encoding="utf-8") as handle:
            text = handle.read()
        updated = re.sub(pattern, replacement, text)
        if updated != text:
            with open(path, "w", encoding="utf-8") as handle:
                handle.write(updated)
            changed += 1
    print(f"rebrand: {changed} files changed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
