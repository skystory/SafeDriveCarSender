# SafeDriveCarSender

Gen5W 헤드유닛(Android 4.4)의 **GPS와 차속을 차량 핫스팟에 연결된 휴대폰으로 보내는** NEMESIS 패키지입니다. HMG-API는 쓰지 않고, 차량을 제어하는 명령은 보내지 않습니다. 휴대폰에서는 [SafeDriveBridge](https://github.com/skystory/SafeDriveBridge)가 받습니다.

> **OPTECH openpilot 전용:** 이 패키지는 [OPTECH-KR/openpilot](https://github.com/OPTECH-KR/openpilot/tree/optech-hkg)의 `optech-hkg` 브랜치 전용입니다.

GPS·차속 읽기, 폰 전송과 수신 확인, 자동 시작, USB 로그 저장은 1.0.5로 DN8 HEV에서 확인했습니다. 1.0.6에서 더한 위치 신뢰도와 재부팅 기록, 1.0.7에서 고친 예비 차속은 실차 확인 전입니다. 설치 파일은 [릴리스](https://github.com/skystory/SafeDriveCarSender/releases)에 있습니다.

## 주요 기능

- 위도·경도·고도와 차속을 0.2초마다 UDP 7726으로 전송 — [전송 형식](docs/PROTOCOL.md)
- 지하에서 출발할 때처럼 위치가 틀릴 수 있으면 휴대폰에 함께 알림(위치 신뢰도)
- NEMESIS의 **런처** 버튼으로 실시간 값과 GPS·핫스팟·휴대폰·전송 상태 표시
- 부팅하면 자동 시작
- 로그 기록과 USB 저장

## 필요한 것

- NEMESIS가 설치된 Gen5W 헤드유닛
- 차량 핫스팟. 내장 Wi-Fi가 없는 차는 [단풍전용와이파이드라이버](https://github.com/skystory/Danpung-Only-WiFidriver)와 USB 동글로 만들 수 있습니다.
- 받는 앱이 설치된 휴대폰

## 설치

- USB 설치: `SafeDriveCarSender-<버전>-usb.zip`을 FAT32 USB 최상위에 풀고, 차를 세운 상태에서 꽂습니다.
- NEMESIS Manager: `SafeDriveCarSender-<버전>-nemesis.zip`

## 사용 방법

1. NEMESIS에서 **런처** 버튼으로 화면을 엽니다.
2. 하늘이 보이는 곳에서 위도·경도·고도가 나오는지 봅니다.
3. 주행하면서 **차속**이 계기판과 같은지 봅니다(조작과 확인은 동승자가).
4. 휴대폰을 차량 핫스팟에 연결하고 받는 앱을 켭니다. 화면에 "수신 확인 1대"가 나오면 전송이 됩니다.

앱 없이 확인하려면 핫스팟에 연결한 노트북에서 `python3 tools/receive_test.py`를 실행합니다. 휴대폰에서는 값이 보이는데 "수신 확인 없음"이 나오면, 앱이 수신 확인을 보내지 않거나 헤드유닛의 방화벽이 막는 것입니다. 전송에는 영향이 없습니다.

## 로그

| 파일 | 내용 | 최대 크기 |
| --- | --- | --- |
| `event.log` | 시작과 재부팅, GPS·차속·핫스팟·폰 상태 변화, 오류, 1분 요약 | 512KB + 지난 파일 1개 |
| `drive.csv` | 위치·차속 기록. 주행 중 1초, 정차 중 10초 간격 | 4MB + 지난 파일 1개 |

**로그 USB 저장**을 누르면 USB의 `SafeDriveCarSender/<날짜-시각>/`에 복사합니다. 앱을 제거하면 차에 남은 로그도 지워집니다.

## 주의할 점

- `drive.csv`에는 **이동 경로가 그대로 남습니다.** 파일을 공유할 때 주의하고, 필요 없으면 **로그 삭제**를 누르세요.
- 전송 내용은 암호화하지 않습니다. 핫스팟 비밀번호를 아는 기기는 위치를 볼 수 있습니다.

## 폴더 구조

| 폴더 | 내용 |
| --- | --- |
| `package/` | NEMESIS 패키지: 정보, 설치·제거·USB 저장 스크립트 |
| `app/` | 전송 앱 |
| `tests/` | 자동 시험과 차량 서비스 흉내 |
| `tools/` | 빌드·배포 스크립트, 아이콘 그리기, 수신 시험 |
| `docs/` | 전송 형식 |
| `dist/` | 만들어진 설치 파일(저장소에 없음) |

| 소스(`app/src/…/safedrivecarsender/`) | 하는 일 |
| --- | --- |
| `SenderService.java` | 0.2초 주기 작업, 상태 변화 기록 |
| `CarLocationReader.java`, `AltitudeFilter.java` | 위치 받기, 위성이 부족할 때 나오는 틀린 고도 걸러 내기 |
| `PositionTrust.java` | 위치를 믿어도 되는지 판단 |
| `RestartReport.java` | 재부팅인지 앱만 다시 시작된 것인지 기록 |
| `VehicleSpeedReader.java` | 차속 읽기. `tm_hscan_service`의 계기판 속도를 쓰고, 안 되면 `BCMManager`를 씀 |
| `BcmScaleChecker.java`, `BcmScaleEstimator.java` | 두 차속을 견줘 `BCMManager` 값에 곱할 배율(1.0 또는 0.5)을 정함 |
| `HotspotNetwork.java` | 핫스팟 주소와 연결된 휴대폰 찾기 |
| `PhoneSender.java`, `CarPacket.java` | UDP 전송, 수신 확인, JSON 만들기 |
| `SenderLog.java`, `UsbLogSaver.java` | 로그, USB 저장 |
| `MainActivity.java` | 화면 |

## 빌드와 배포

Windows에서 Android Studio(JDK 17 이상, Android SDK)와 Python 3이 필요합니다.

| 명령 | 하는 일 |
| --- | --- |
| `build.bat` | 시험하고 빌드해 `dist/`에 `SafeDriveCarSender-<버전>-usb.zip`, `SafeDriveCarSender-<버전>-nemesis.zip` 만들기 |
| `build.bat -Version 1.2.3` | 버전을 올리고 빌드 |
| `release.bat` | 작업 메모의 새 작업을 읽어 커밋·푸시하고, 새 버전이면 GitHub 릴리스까지 만들기 (관리자용) |
| `release.bat -DryRun` | 무엇을 올릴지 미리보기 |

Linux에서는 `PLATFORM_JAR`와 `D8_JAR`(또는 `BUILD_TOOLS`)를 지정하고 `python3 tools/build_app.py`를 실행합니다. 차량 셸(mksh)이 필요한 시험은 Linux에서만 합니다.

서명 키 `app/release.keystore`는 저장소에 없습니다. 다른 키로 서명한 앱은 이미 설치한 앱을 업데이트할 수 없습니다.

## 저장소에 올리지 않는 것

서명 키, 작업 메모(`WORKLOG.md`), 빌드 결과(`dist/`, `build/`, `out/`), PC 설정, 로그는 올리지 않습니다. 규칙은 [`.gitignore`](.gitignore)에 있습니다. 설치 파일은 릴리스에서 받을 수 있습니다.
