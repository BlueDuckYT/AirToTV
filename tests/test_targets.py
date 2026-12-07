"""Pure parts of the TV drivers: SSDP parsing, DLNA SOAP, Roku info, device grouping, prefs."""

import json

import pytest

from airtotv import prefs
from airtotv.targets import Device, Target, TargetError, group_targets, select
from airtotv.targets import dlna, roku, ssdp


# ---- SSDP ----------------------------------------------------------------------------

def test_parse_response():
    data = (b"HTTP/1.1 200 OK\r\nCache-Control: max-age=3600\r\nST: roku:ecp\r\n"
            b"USN: uuid:roku:ecp:X025\r\nLocation: http://192.168.1.165:8060/\r\nServer: Roku/12\r\n\r\n")
    r = ssdp.parse_response(data, "192.168.1.165")
    assert (r.location, r.st, r.address) == ("http://192.168.1.165:8060/", "roku:ecp", "192.168.1.165")


def test_parse_response_ignores_searches_and_missing_location():
    assert ssdp.parse_response(b"M-SEARCH * HTTP/1.1\r\nST: ssdp:all\r\n\r\n", "x") is None
    assert ssdp.parse_response(b"HTTP/1.1 200 OK\r\nST: x\r\n\r\n", "x") is None


DESCRIPTION = b"""<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0">
  <URLBase>http://192.168.1.50:9197/</URLBase>
  <device>
    <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
    <friendlyName>[TV] Living Room</friendlyName>
    <manufacturer>Samsung Electronics</manufacturer>
    <modelName>QE55Q80</modelName>
    <UDN>uuid:abc</UDN>
    <serviceList>
      <service>
        <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
        <controlURL>/upnp/control/RenderingControl1</controlURL>
      </service>
    </serviceList>
    <deviceList><device><serviceList>
      <service>
        <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
        <controlURL>upnp/control/AVTransport1</controlURL>
      </service>
    </serviceList></device></deviceList>
  </device>
</root>"""


def test_parse_description_reads_names_and_embedded_services():
    d = ssdp.parse_description(DESCRIPTION, "http://192.168.1.50:9197/dmr")
    assert d.friendly_name == "[TV] Living Room"
    assert d.manufacturer == "Samsung Electronics"
    assert d.address == "192.168.1.50"
    assert d.udn == "uuid:abc"
    assert d.services[dlna.AVTRANSPORT] == "http://192.168.1.50:9197/upnp/control/AVTransport1"


def test_search_message_is_valid_ssdp():
    msg = ssdp._search_message("roku:ecp").decode()
    assert msg.startswith("M-SEARCH * HTTP/1.1\r\n")
    assert "ST: roku:ecp\r\n" in msg and msg.endswith("\r\n\r\n")


# ---- DLNA ----------------------------------------------------------------------------

def test_didl_escapes_url():
    out = dlna.didl("http://pc:7890/live/stream.ts?a=1&b=2")
    assert "a=1&amp;b=2" in out
    assert "object.item.videoItem" in out
    assert "video/mp2t" in out


def test_soap_envelope():
    body = dlna.soap_envelope("SetAVTransportURI", {"InstanceID": "0", "CurrentURI": "http://x/&"}).decode()
    assert f'<u:SetAVTransportURI xmlns:u="{dlna.AVTRANSPORT}">' in body
    assert "<CurrentURI>http://x/&amp;</CurrentURI>" in body


@pytest.mark.parametrize("maker, model, kind", [
    ("Samsung Electronics", "QE55Q80", "smarttv"),
    ("LG Electronics", "OLED55C1", "smarttv"),
    ("Microsoft Corporation", "Xbox One", "renderer"),
    ("Acme", "Living Room TV", "smarttv"),
])
def test_dlna_kind(maker, model, kind):
    assert dlna.kind_for(maker, model) == kind


# ---- Roku ----------------------------------------------------------------------------

def test_roku_device_info():
    info = roku.parse_device_info(b"""<?xml version="1.0" encoding="UTF-8" ?>
<device-info><serial-number>X025</serial-number><model-name>Streaming Stick 4K</model-name>
<user-device-name>Den</user-device-name></device-info>""")
    assert info["serial-number"] == "X025"
    assert info["user-device-name"] == "Den"


# ---- grouping and selection -------------------------------------------------------------

def _t(protocol, kind, name="TV", address="10.0.0.2", **kw):
    return Target(id=f"{protocol}:{address}", protocol=protocol, kind=kind, name=name, address=address, **kw)


def test_group_by_address_and_rank():
    devices = group_targets([
        _t("airplay", "airplay", "Stick", "10.0.0.5"),
        _t("roku", "roku", "Stick", "10.0.0.5"),
        _t("airplay", "appletv", "Basement", "10.0.0.9"),
        _t("dlna", "renderer", "XBOX", "10.0.0.7"),
    ])
    assert [d.name for d in devices] == ["Basement", "Stick", "XBOX"]  # Apple TV, then Roku, then DLNA
    stick = devices[1]
    assert [t.protocol for t in stick.targets] == ["roku", "airplay"]
    assert stick.kind == "roku"
    assert stick.target("airplay").protocol == "airplay"
    assert stick.target("cast").protocol == "roku"  # unknown protocol falls back to the best one


def test_select():
    devices = group_targets([_t("airplay", "appletv", "Basement", "10.0.0.9"), _t("roku", "roku", "Den", "10.0.0.5")])
    assert select(devices, "den").name == "Den"
    assert select(devices, "10.0.0.9").name == "Basement"
    assert select(devices, "roku:10.0.0.5").name == "Den"
    with pytest.raises(TargetError):
        select(devices, None)  # two devices and no choice
    with pytest.raises(TargetError):
        select(devices, "kitchen")
    assert select(devices[:1], None).name == "Basement"


# ---- prefs ---------------------------------------------------------------------------

def test_prefs_round_trip_and_unknown_keys(tmp_path):
    f = tmp_path / "settings.json"
    f.write_text(json.dumps({"fps": 60, "via": {"roku:1": "airplay"}, "bogus": 1}))
    p = prefs.load(f)
    assert p["fps"] == 60 and p["via"] == {"roku:1": "airplay"} and "bogus" not in p
    prefs.save(p, f)
    assert json.loads(f.read_text())["via"] == {"roku:1": "airplay"}


def test_prefs_to_settings():
    s = prefs.to_settings({**prefs.DEFAULTS, "resolution": "1280x720", "bitrate_mbps": 6.5})
    assert (s.width, s.height, s.video_bitrate) == (1280, 720, "6.5M")
    with pytest.raises(ValueError):
        prefs.to_settings({**prefs.DEFAULTS, "resolution": "huge"})
