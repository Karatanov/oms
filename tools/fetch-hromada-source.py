"""Retrieve only ADM3 from the public HDX archive using verified HTTP ranges.

The full archive also contains ~30,000 settlement footprints; shipping or
downloading them is unnecessary for the hromada overlay.
"""
import argparse
import io
import re
import urllib.request
import zipfile
from pathlib import Path

SOURCE = 'https://data.humdata.org/dataset/d23f529f-31e4-4021-a65b-13987e5cfb42/resource/329f4f3d-66e6-4e52-bc39-b06525b511cf/download/ukr_admin_boundaries.geojson.zip'


class RangeArchive(io.RawIOBase):
    def __init__(self, url):
        self.url, self.position = url, 0
        with urllib.request.urlopen(urllib.request.Request(url, headers={'Range': 'bytes=-65536'}), timeout=45) as response:
            match = re.fullmatch(r'bytes (\d+)-(\d+)/(\d+)', response.headers.get('Content-Range', ''))
            if response.status != 206 or not match:
                raise ValueError('Source does not support verified range access')
            self.tail_start, _, self.length = map(int, match.groups())
            self.tail = response.read()

    def seekable(self):
        return True

    def tell(self):
        return self.position

    def seek(self, offset, whence=0):
        self.position = offset + (self.position if whence == 1 else self.length if whence == 2 else 0)
        return self.position

    def read(self, size=-1):
        start = self.position
        end = min(self.length, start + size) if size >= 0 else self.length
        if end <= start:
            return b''
        if start >= self.tail_start:
            data = self.tail[start - self.tail_start:end - self.tail_start]
        else:
            request = urllib.request.Request(self.url, headers={'Range': f'bytes={start}-{end - 1}'})
            with urllib.request.urlopen(request, timeout=90) as response:
                if response.status != 206 or response.headers.get('Content-Range') != f'bytes {start}-{end - 1}/{self.length}':
                    raise ValueError('Source returned an unexpected byte range')
                data = response.read()
        if len(data) != end - start:
            raise ValueError('Truncated source range')
        self.position = end
        return data


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--output', type=Path)
    args = parser.parse_args()
    with zipfile.ZipFile(RangeArchive(SOURCE)) as archive:
        members = [item for item in archive.infolist() if 'admin3' in item.filename.lower() and item.filename.lower().endswith('.geojson')]
        print([(item.filename, item.file_size, item.compress_size) for item in members])
        if args.output:
            if len(members) != 1:
                raise ValueError('Expected exactly one ADM3 GeoJSON member')
            # ZipFile.read verifies the member CRC; no archive paths are extracted.
            args.output.write_bytes(archive.read(members[0]))
