# lib/ — bundled libusb

`libusb-1.0.so.0` is libusb 1.0.27 for x86-64 Linux, taken unchanged from the Ubuntu 24.04 package
`libusb-1.0-0` (2:1.0.27-1). The open3d wheel links against it; the WSL distro this was built on has no apt/sudo,
so `eitscan/__init__.py` preloads this copy with `ctypes.CDLL(..., RTLD_GLOBAL)`. On a system with libusb
installed (`apt install libusb-1.0-0`) the file is not needed. Only the SONAME file is kept (the former
`libusb-1.0.so.0.4.0` was a byte-identical copy).

Licence: GNU Lesser General Public License v2.1 or later (LGPL-2.1+). Source code: https://libusb.info and
https://github.com/libusb/libusb (tag v1.0.27); Ubuntu source package `libusb-1.0` 2:1.0.27-1.
