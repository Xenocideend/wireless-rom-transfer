"""Entry point for the packaged app (PyInstaller needs a script, not a package's __main__)."""
import sys

from wireless_rom_transfer.__main__ import main

sys.exit(main())
