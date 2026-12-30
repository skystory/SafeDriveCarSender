#!/usr/bin/env python3
"""NEMESIS 패키지 ZIP 과 USB 설치 ZIP 을 dist 폴더에 만들고, 만든 파일을 다시 열어 확인한다.

tools/build_app.py 가 APK 를 만든 뒤 자동으로 실행한다."""
import hashlib
import io
import re
import zipfile
from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parents[1]
PACKAGE_ID = 'SafeDriveCarSender'
APP_ID = 'io.github.skystory.safedrivecarsender'
APK_FILE = PROJECT_ROOT / 'app/out/SafeDriveCarSender.apk'
PACKAGE_FOLDER = PROJECT_ROOT / 'package'
DIST_FOLDER = PROJECT_ROOT / 'dist'
FIXED_TIME = (2026, 12, 28, 0, 0, 0)               # 같은 입력이면 같은 ZIP 이 나오게


def build_zip(zip_entries):
    zip_buffer = io.BytesIO()
    with zipfile.ZipFile(zip_buffer, 'w') as archive:
        for entry_name, entry_data in zip_entries.items():
            entry_info = zipfile.ZipInfo(entry_name, FIXED_TIME)
            entry_info.create_system = 3               # 유닉스 권한을 남긴다
            entry_info.external_attr = (0o100755 if entry_name.endswith('.sh') else 0o100644) << 16
            entry_info.compress_type = zipfile.ZIP_STORED if entry_name.endswith(('.apk', '.zip')) else zipfile.ZIP_DEFLATED
            archive.writestr(entry_info, entry_data)
    return zip_buffer.getvalue()


def metadata_value(metadata, key):
    return re.search(rf'^{re.escape(key)}="?(.*?)"?$', metadata, re.M).group(1)


def verify_package(package_data, metadata, version):
    with zipfile.ZipFile(io.BytesIO(package_data)) as package:
        assert package.testzip() is None
        for hook_key in ('postinstall', 'preuninstall', 'favicon', 'path'):
            assert metadata_value(metadata, hook_key) in package.namelist(), f'{hook_key} 파일 없음'
        for entry_name in package.namelist():
            if entry_name.endswith('.sh'):
                assert b'\r' not in package.read(entry_name), f'{entry_name}: 줄바꿈이 CRLF'
        with zipfile.ZipFile(io.BytesIO(package.read(metadata_value(metadata, 'path')))) as apk:
            manifest = apk.read('AndroidManifest.xml')
            for required_text in (APP_ID, version):
                assert required_text.encode('utf-16le') in manifest or required_text.encode() in manifest, f'APK 에 {required_text} 없음'
            assert any(name.startswith('META-INF/') and name.endswith('.RSA') for name in apk.namelist()), 'v1 서명 없음'
    assert metadata_value(metadata, 'id') == PACKAGE_ID
    assert metadata_value(metadata, 'package') == APP_ID


def main():
    metadata = (PACKAGE_FOLDER / 'NEMESIS.data').read_text(encoding='utf-8')
    version = metadata_value(metadata, 'package-version')
    package_entries = {'NEMESIS.data': metadata.encode()}
    for package_file in sorted(PACKAGE_FOLDER.rglob('*')):
        entry_name = package_file.relative_to(PACKAGE_FOLDER).as_posix()
        if package_file.is_file() and entry_name != 'NEMESIS.data' and package_file.name != 'desktop.ini':
            package_entries[entry_name] = package_file.read_bytes()
    package_entries[metadata_value(metadata, 'path')] = APK_FILE.read_bytes()
    package_data = build_zip(package_entries)
    verify_package(package_data, metadata, version)

    package_path = f'packages/{PACKAGE_ID}.zip'
    usb_metadata = f'[nemesis]\nversion=1.0\ntype=install\npath={package_path}\n'
    usb_readme = (f'SafeDriveCarSender {version}\n\n'
                  '이 ZIP 을 FAT32 USB 최상위에 풀고, 차를 세운 상태에서 헤드유닛에 꽂아 NEMESIS 로 설치합니다.\n')
    usb_data = build_zip({'NEMESIS.data': usb_metadata.encode(), 'README.txt': usb_readme.encode(), package_path: package_data})

    DIST_FOLDER.mkdir(exist_ok=True)
    for release_name, release_data in ((f'{PACKAGE_ID}-{version}-nemesis.zip', package_data), (f'{PACKAGE_ID}-{version}-usb.zip', usb_data)):
        (DIST_FOLDER / release_name).write_bytes(release_data)
        print(f'{hashlib.sha256(release_data).hexdigest()}  dist/{release_name}')


if __name__ == '__main__':
    main()
