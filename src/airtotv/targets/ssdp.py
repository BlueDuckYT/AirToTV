"""SSDP (UPnP) discovery: finds Rokus, Fire TVs (via DIAL) and DLNA TVs in one search."""

from __future__ import annotations

import asyncio
import logging
import select
import socket
import time
import urllib.request
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from urllib.parse import urljoin, urlsplit

log = logging.getLogger(__name__)

MULTICAST = ("239.255.255.250", 1900)
SEARCH_TARGETS = (
    "roku:ecp",
    "urn:schemas-upnp-org:device:MediaRenderer:1",
    "urn:dial-multiscreen-org:service:dial:1",
)


@dataclass
class Response:
    location: str
    st: str
    usn: str
    server: str
    address: str


@dataclass
class Description:
    location: str
    address: str
    friendly_name: str = ""
    manufacturer: str = ""
    model_name: str = ""
    model_number: str = ""
    udn: str = ""
    device_type: str = ""
    services: dict[str, str] = field(default_factory=dict)  # serviceType -> absolute control URL
    search_targets: set[str] = field(default_factory=set)


def parse_response(data: bytes, address: str) -> Response | None:
    text = data.decode("utf-8", errors="replace")
    lines = text.split("\r\n") if "\r\n" in text else text.split("\n")
    if not lines or not (lines[0].startswith("HTTP/1.1 200") or lines[0].startswith("NOTIFY")):
        return None
    headers = {}
    for line in lines[1:]:
        key, sep, value = line.partition(":")
        if sep:
            headers[key.strip().lower()] = value.strip()
    if "location" not in headers:
        return None
    return Response(headers["location"], headers.get("st", headers.get("nt", "")), headers.get("usn", ""),
                    headers.get("server", ""), address)


def local_ipv4_addresses() -> list[str]:
    """This PC's LAN IPv4 addresses, the default route's first.

    Windows sends multicast out of one interface only (often a virtual adapter, not
    Wi-Fi), so SSDP must be sent from each interface explicitly.
    """
    found: list[str] = []
    probe = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        probe.connect(("192.168.0.1", 1900))  # picks a route, sends nothing
        found.append(probe.getsockname()[0])
    except OSError:
        pass
    finally:
        probe.close()
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            found.append(info[4][0])
    except OSError:
        pass
    seen: list[str] = []
    for ip in found:
        if ip not in seen and not ip.startswith(("127.", "169.254.", "0.")):
            seen.append(ip)
    return seen


def _search_message(st: str) -> bytes:
    return (
        "M-SEARCH * HTTP/1.1\r\n"
        f"HOST: {MULTICAST[0]}:{MULTICAST[1]}\r\n"
        'MAN: "ssdp:discover"\r\n'
        "MX: 2\r\n"
        f"ST: {st}\r\n\r\n"
    ).encode()


def _open_socket(interface: str | None) -> socket.socket:
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM, socket.IPPROTO_UDP)
    sock.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_TTL, 2)
    if interface:
        sock.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_IF, socket.inet_aton(interface))
    sock.bind((interface or "", 0))
    sock.setblocking(False)
    return sock


def search(timeout: float = 4, targets=SEARCH_TARGETS) -> list[Response]:
    """Send M-SEARCH for each target on every interface and collect replies until the timeout."""
    sockets: list[socket.socket] = []
    for interface in local_ipv4_addresses() or [None]:
        try:
            sockets.append(_open_socket(interface))
        except OSError as exc:
            log.debug("ssdp: cannot use interface %s: %s", interface, exc)
    responses: dict[tuple[str, str], Response] = {}
    try:
        for _round in range(2):  # UDP may drop a packet; ask twice
            for st in targets:
                for sock in sockets:
                    try:
                        sock.sendto(_search_message(st), MULTICAST)
                    except OSError as exc:
                        log.debug("ssdp send failed: %s", exc)
        deadline = time.monotonic() + timeout
        while sockets and time.monotonic() < deadline:
            readable, _, _ = select.select(sockets, [], [], min(0.3, max(0.0, deadline - time.monotonic())))
            for sock in readable:
                try:
                    data, (addr, _port) = sock.recvfrom(65507)
                except OSError:
                    continue
                resp = parse_response(data, addr)
                if resp:
                    responses[(resp.location, resp.st)] = resp
    finally:
        for sock in sockets:
            sock.close()
    return list(responses.values())


def _text(el, path: str, ns: dict) -> str:
    found = el.find(path, ns)
    return (found.text or "").strip() if found is not None and found.text else ""


def parse_description(xml_bytes: bytes, location: str) -> Description:
    root = ET.fromstring(xml_bytes)
    ns = {"d": root.tag.split("}")[0].strip("{")} if root.tag.startswith("{") else {}
    p = "d:" if ns else ""
    base = _text(root, f"{p}URLBase", ns) or location
    device = root.find(f"{p}device", ns)
    desc = Description(location=location, address=urlsplit(location).hostname or "")
    if device is None:
        return desc
    desc.friendly_name = _text(device, f"{p}friendlyName", ns)
    desc.manufacturer = _text(device, f"{p}manufacturer", ns)
    desc.model_name = _text(device, f"{p}modelName", ns)
    desc.model_number = _text(device, f"{p}modelNumber", ns)
    desc.udn = _text(device, f"{p}UDN", ns)
    desc.device_type = _text(device, f"{p}deviceType", ns)
    # Services can sit on the root device or on embedded devices.
    for service in root.iter(f"{{{ns['d']}}}service" if ns else "service"):
        stype = _text(service, f"{p}serviceType", ns)
        control = _text(service, f"{p}controlURL", ns)
        if stype and control:
            desc.services.setdefault(stype, urljoin(base, control))
    return desc


def fetch(url: str, timeout: float = 4, data: bytes | None = None, headers: dict | None = None,
          method: str | None = None) -> bytes:
    req = urllib.request.Request(url, data=data, headers=headers or {}, method=method)
    with urllib.request.urlopen(req, timeout=timeout) as resp:  # noqa: S310 - LAN devices only
        return resp.read()


def _describe(responses: list[Response]) -> list[Description]:
    by_location: dict[str, Description] = {}
    for resp in responses:
        desc = by_location.get(resp.location)
        if desc is None:
            if resp.st == "roku:ecp":
                # Roku's ECP location isn't a UPnP description; the driver queries it itself.
                desc = Description(location=resp.location, address=resp.address)
            else:
                try:
                    desc = parse_description(fetch(resp.location), resp.location)
                except Exception as exc:  # noqa: BLE001
                    log.debug("could not read %s: %s", resp.location, exc)
                    continue
            desc.address = desc.address or resp.address
            by_location[resp.location] = desc
        desc.search_targets.add(resp.st)
    return list(by_location.values())


async def search_and_describe(timeout: float = 4) -> list[Description]:
    loop = asyncio.get_running_loop()
    responses = await loop.run_in_executor(None, search, timeout)
    return await loop.run_in_executor(None, _describe, responses)
