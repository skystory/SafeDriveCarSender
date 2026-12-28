#!/usr/bin/env python3
"""package/scripts/save-usb.sh 를 헤드유닛과 같은 셸(mksh)로 실제 실행해 본다."""
import os
import shutil
import subprocess
import tempfile
from pathlib import Path

SAVE_SCRIPT = Path(__file__).resolve().parents[1] / 'package/scripts/save-usb.sh'
UNIT_SHELL = shutil.which('mksh') or '/bin/sh'

with tempfile.TemporaryDirectory() as temp_name:
    temp_folder = Path(temp_name)
    log_folder, first_usb, second_usb = temp_folder / 'logs', temp_folder / 'usb0', temp_folder / 'usb1'
    for folder in (log_folder, first_usb, second_usb):
        folder.mkdir()
    mounts_file = temp_folder / 'mounts'

    def save(mounted_usbs):
        mounts_file.write_text('rootfs / rootfs ro 0 0\n' + ''.join(f'/dev/block/sda1 {usb} vfat rw 0 0\n' for usb in mounted_usbs))
        environment = dict(os.environ, MOUNTS_FILE=str(mounts_file), USB_ROOTS=f'{first_usb} {second_usb}')
        completed = subprocess.run([UNIT_SHELL, str(SAVE_SCRIPT), str(log_folder), '20261228-133000'],
                                   env=environment, capture_output=True, text=True, timeout=10)
        return completed.stdout.strip()

    assert save([second_usb]) == '@no-log'
    (log_folder / 'event.log').write_text('이벤트\n', encoding='utf-8')
    (log_folder / 'drive.csv').write_text('time\n1\n')
    assert save([]) == '@no-usb'
    assert save([second_usb]) == '@saved SafeDriveCarSender/20261228-133000'
    saved_folder = second_usb / 'SafeDriveCarSender/20261228-133000'
    assert sorted(saved.name for saved in saved_folder.iterdir()) == ['drive.csv', 'event.log']
    assert (saved_folder / 'event.log').read_bytes() == (log_folder / 'event.log').read_bytes()
    assert not any(first_usb.iterdir())                    # 꽂혀 있지 않은 곳에는 쓰지 않는다
    (first_usb / 'SafeDriveCarSender').write_text('폴더를 만들 수 없게 막는 파일')
    assert save([first_usb]) == '@failed'
print(f'USB 저장 스크립트 통과 ({UNIT_SHELL})')
