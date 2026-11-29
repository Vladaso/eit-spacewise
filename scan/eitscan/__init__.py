"""eitscan - furniture dimension estimation from a phone video (EiT group 7 demo).

Pipeline: video -> frames -> Depth Anything 3 (any-view) -> metric scale (DA3-metric)
-> coloured point cloud -> floor removal -> object cluster -> gravity-aligned box -> W x D x H.
"""

import ctypes as _ctypes
import os as _os
from pathlib import Path as _Path

__version__ = "0.1.0"

PROJECT_DIR = _Path(__file__).resolve().parent.parent
_os.environ.setdefault("HF_HOME", str(PROJECT_DIR / "models"))

# open3d's wheel links libusb-1.0.so.0 which is not installed on this WSL (no apt).
# We ship the Ubuntu library in lib/ and preload it so the dynamic loader finds it.
_libusb = PROJECT_DIR / "lib" / "libusb-1.0.so.0"
if _libusb.exists():
    try:
        _ctypes.CDLL(str(_libusb), mode=_ctypes.RTLD_GLOBAL)
    except OSError:
        pass
