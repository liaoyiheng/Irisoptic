"""Decode one synthetic 16x16 frame through a registered URL using libmpv."""
import argparse
import ctypes as c
from pathlib import Path
import struct
import tempfile
import time


class Event(c.Structure):
    _fields_ = [('event_id', c.c_int), ('error', c.c_int), ('userdata', c.c_uint64), ('data', c.c_void_p)]


class End(c.Structure):
    _fields_ = [('reason', c.c_int), ('error', c.c_int)]


def require_success(code, stage):
    if code < 0:
        raise RuntimeError(f'{stage} failed, mpv code {code}')


def check(library, url):
    mpv = c.CDLL(str(library.resolve()))
    mpv.mpv_create.restype = c.c_void_p
    mpv.mpv_set_option_string.argtypes = [c.c_void_p, c.c_char_p, c.c_char_p]
    mpv.mpv_initialize.argtypes = [c.c_void_p]
    mpv.mpv_command.argtypes = [c.c_void_p, c.POINTER(c.c_char_p)]
    mpv.mpv_wait_event.argtypes = [c.c_void_p, c.c_double]
    mpv.mpv_wait_event.restype = c.POINTER(Event)
    mpv.mpv_terminate_destroy.argtypes = [c.c_void_p]
    mpv.mpv_terminate_destroy.restype = None
    with tempfile.TemporaryDirectory() as out:
        player = mpv.mpv_create()
        if not player:
            raise RuntimeError('mpv_create returned null')
        try:
            for key, value in {'config':'no', 'load-scripts':'no', 'hwdec':'no', 'audio':'no', 'vo':'image', 'vo-image-format':'png', 'vo-image-outdir':out, 'frames':'1'}.items():
                require_success(mpv.mpv_set_option_string(player, key.encode(), value.encode()), key)
            require_success(mpv.mpv_initialize(player), 'initialize')
            args = (c.c_char_p * 4)(b'loadfile', url.encode(), b'replace', None)
            require_success(mpv.mpv_command(player, args), 'loadfile')
            deadline = time.monotonic() + 15
            while time.monotonic() < deadline:
                event = mpv.mpv_wait_event(player, 0.25).contents
                if event.event_id == 7:  # MPV_EVENT_END_FILE
                    end = c.cast(event.data, c.POINTER(End)).contents
                    if (end.reason, end.error) != (0, 0):
                        raise RuntimeError(f'END_FILE reason={end.reason} error={end.error}')
                    break
            else:
                raise TimeoutError('No END_FILE during decode')
        finally:
            mpv.mpv_terminate_destroy(player)
        images = list(Path(out).glob('*.png'))
        if len(images) != 1:
            raise RuntimeError(f'Expected 1 decoded image, got {len(images)}')
        data = images[0].read_bytes()
        if data[:8] != b'\x89PNG\r\n\x1a\n' or struct.unpack('>II', data[16:24]) != (16, 16):
            raise ValueError('Unexpected first frame')
        print('PASS: libmpv decoded the proxied synthetic video into one 16x16 PNG')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('library', type=Path, help='Path to installed libmpv')
    parser.add_argument('url', help='Loopback video URL returned by the tested proxy')
    args = parser.parse_args()
    check(args.library, args.url)
