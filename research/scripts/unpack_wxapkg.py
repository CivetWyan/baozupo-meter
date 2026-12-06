"""Extract an unencrypted wxapkg without executing its JavaScript."""
import hashlib
import json
import struct
import sys
from pathlib import Path


def unpack(source, destination):
    source, destination = Path(source), Path(destination).resolve()
    data = source.read_bytes()
    if len(data) < 18 or data[0] != 0xBE or data[13] != 0xED:
        raise ValueError('Not an unencrypted wxapkg')
    position = 14

    def integer():
        nonlocal position
        value = struct.unpack_from('>I', data, position)[0]
        position += 4
        return value

    count = integer()
    manifest = []
    for _ in range(count):
        length = integer()
        name = data[position:position + length].decode('utf-8')
        position += length
        offset, size = integer(), integer()
        target = (destination / name.lstrip('/')).resolve()
        if not target.is_relative_to(destination) or offset + size > len(data):
            raise ValueError('Invalid package member')
        target.parent.mkdir(parents=True, exist_ok=True)
        content = data[offset:offset + size]
        target.write_bytes(content)
        manifest.append(dict(path=name, offset=offset, size=size,
                             sha256=hashlib.sha256(content).hexdigest()))
    destination.mkdir(parents=True, exist_ok=True)
    (destination.parent / (destination.name + '.manifest.json')).write_text(
        json.dumps(dict(source=str(source), sha256=hashlib.sha256(data).hexdigest(),
                        members=manifest), indent=2))
    print(f'{source}: extracted {count} members to {destination}')


if __name__ == '__main__':
    unpack(*sys.argv[1:])
