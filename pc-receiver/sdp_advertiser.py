"""Windows Winsock Bluetooth SDP service registration for Serial Port Profile (SPP)."""

from __future__ import annotations

import ctypes
from ctypes import wintypes
import sys


SPP_GUID_BYTES = bytes.fromhex("0111000000001000800000805F9B34FB")


class GUID(ctypes.Structure):
    _fields_ = [
        ("Data1", wintypes.DWORD),
        ("Data2", wintypes.WORD),
        ("Data3", wintypes.WORD),
        ("Data4", ctypes.c_ubyte * 8),
    ]


class SOCKADDR_BTH(ctypes.Structure):
    _pack_ = 1
    _fields_ = [
        ("addressFamily", wintypes.USHORT),
        ("btAddr", ctypes.c_uint64),
        ("serviceClassId", GUID),
        ("port", wintypes.ULONG),
    ]


class SOCKET_ADDRESS(ctypes.Structure):
    _fields_ = [
        ("lpSockaddr", ctypes.POINTER(SOCKADDR_BTH)),
        ("iSockaddrLength", ctypes.c_int),
    ]


class CSADDR_INFO(ctypes.Structure):
    _fields_ = [
        ("LocalAddr", SOCKET_ADDRESS),
        ("RemoteAddr", SOCKET_ADDRESS),
        ("iSocketType", ctypes.c_int),
        ("iProtocol", ctypes.c_int),
    ]


class WSAQUERYSETW(ctypes.Structure):
    _fields_ = [
        ("dwSize", wintypes.DWORD),
        ("lpszServiceInstanceName", wintypes.LPWSTR),
        ("lpServiceClassId", ctypes.POINTER(GUID)),
        ("lpVersion", ctypes.c_void_p),
        ("lpszComment", wintypes.LPWSTR),
        ("dwNameSpace", wintypes.DWORD),
        ("lpNSProviderId", ctypes.c_void_p),
        ("lpszContext", wintypes.LPWSTR),
        ("dwNumberOfProtocols", wintypes.DWORD),
        ("lpafpProtocols", ctypes.c_void_p),
        ("lpszQueryString", wintypes.LPWSTR),
        ("dwNumberOfCsAddrs", wintypes.DWORD),
        ("lpcsaBuffer", ctypes.POINTER(CSADDR_INFO)),
        ("dwOutputFlags", wintypes.DWORD),
        ("lpBlob", ctypes.c_void_p),
    ]


def _spp_guid() -> GUID:
    # SerialPortServiceClass_UUID: {00001101-0000-1000-8000-00805F9B34FB}
    d4 = (ctypes.c_ubyte * 8)(0x80, 0x00, 0x00, 0x80, 0x5F, 0x9B, 0x34, 0xFB)
    return GUID(0x00001101, 0x0000, 0x1000, d4)


class SdpServiceRegistration:
    """Registers an RFCOMM SPP service record on Windows so Android discovers it via UUID."""

    NS_BTH = 16
    RNRSERVICE_REGISTER = 0
    RNRSERVICE_DELETE = 2
    AF_BTH = 32
    BTHPROTO_RFCOMM = 3
    SOCK_STREAM = 1

    def __init__(self, port: int, service_name: str = "PS3 DualShock 3 Receiver") -> None:
        self.port = port
        self.service_name = service_name
        self._registered = False
        self._queryset: WSAQUERYSETW | None = None
        self._keepalive_refs: list[object] = []

    def register(self) -> bool:
        if sys.platform != "win32":
            return False
        try:
            ws2 = ctypes.WinDLL("ws2_32", use_last_error=True)
            guid = _spp_guid()
            sockaddr = SOCKADDR_BTH()
            sockaddr.addressFamily = self.AF_BTH
            sockaddr.btAddr = 0
            sockaddr.serviceClassId = guid
            sockaddr.port = self.port

            csaddr = CSADDR_INFO()
            csaddr.LocalAddr.lpSockaddr = ctypes.pointer(sockaddr)
            csaddr.LocalAddr.iSockaddrLength = ctypes.sizeof(SOCKADDR_BTH)
            csaddr.RemoteAddr.lpSockaddr = None
            csaddr.RemoteAddr.iSockaddrLength = 0
            csaddr.iSocketType = self.SOCK_STREAM
            csaddr.iProtocol = self.BTHPROTO_RFCOMM

            qs = WSAQUERYSETW()
            qs.dwSize = ctypes.sizeof(WSAQUERYSETW)
            qs.lpszServiceInstanceName = self.service_name
            qs.lpServiceClassId = ctypes.pointer(guid)
            qs.lpszComment = "Wireless Android PS3 DualShock 3 Bridge"
            qs.dwNameSpace = self.NS_BTH
            qs.dwNumberOfCsAddrs = 1
            qs.lpcsaBuffer = ctypes.pointer(csaddr)

            self._keepalive_refs = [guid, sockaddr, csaddr, qs]
            self._queryset = qs

            res = ws2.WSASetServiceW(ctypes.byref(qs), self.RNRSERVICE_REGISTER, 0)
            self._registered = res == 0
            return self._registered
        except Exception:
            self._registered = False
            return False

    def unregister(self) -> None:
        if not self._registered or self._queryset is None or sys.platform != "win32":
            return
        try:
            ws2 = ctypes.WinDLL("ws2_32", use_last_error=True)
            ws2.WSASetServiceW(ctypes.byref(self._queryset), self.RNRSERVICE_DELETE, 0)
        except Exception:
            pass
        finally:
            self._registered = False
            self._keepalive_refs.clear()
