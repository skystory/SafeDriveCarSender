# SafeDriveCarSender

Gen5W 헤드유닛(Android 4.4)의 **GPS와 차속**을 차량 핫스팟에 연결된 휴대폰으로 보내는 NEMESIS 패키지입니다. HMG-API는 쓰지 않습니다.

현재 버전: **1.0.4**. GPS·차속 읽기, 폰 전송, 자동 시작, USB 로그 저장은 1.0.1로 실차(DN8 HEV, 261103)에서 확인했습니다. 1.0.2~1.0.3에서 바꾼 고도 처리는 **실차 확인 전입니다.**

## 기능

- 위도·경도·고도(LocationManager)와 차속(순정 시스템 서비스)을 0.2초마다 UDP 7726으로 전송 — [전송 형식](docs/PROTOCOL.md)
- NEMESIS의 **런처** 버튼을 누르면 실시간 값과 GPS·핫스팟·휴대폰·전송 상태 표시
- 부팅하면 자동으로 시작
- 로그 기록, USB 저장

## 설치

- NEMESIS 패키지: `SafeDriveCarSender-1.0.4-nemesis.zip`
- USB 설치: `SafeDriveCarSender-1.0.4-usb.zip`을 FAT32 USB 최상위에 풀고, 차를 세운 상태에서 꽂아 설치

## 차에서 확인할 것

1. **런처** 버튼으로 화면을 엽니다.
2. 하늘이 보이는 곳에서 위도·경도·고도가 나오는지 봅니다.
3. 주행하면서 **차속**이 계기판과 같은지 봅니다(조작과 확인은 동승자가). 화면에 GPS 속도도 함께 나옵니다.
4. 핫스팟에 연결한 노트북이나 폰(Termux 등)에서 `python3 tools/receive_test.py`를 실행합니다. 화면에 "수신 확인 1대"가 나오면 전송이 됩니다.

폰에서는 값이 보이는데 화면에 "수신 확인 없음"이 나오면, 폰의 앱이 수신 확인을 보내지 않거나 헤드유닛의 방화벽이 막는 것입니다. 전송에는 영향이 없습니다.

## 로그

| 파일 | 내용 | 최대 크기 |
| --- | --- | --- |
| `event.log` | 시작, GPS·차속·핫스팟·폰 상태 변화, 오류, 1분 요약 | 512KB + 지난 파일 1개 |
| `drive.csv` | 위치·차속 기록. 주행 중 1초, 정차 중 10초 간격 | 4MB + 지난 파일 1개 |

- **로그 USB 저장**: USB의 `SafeDriveCarSender/<날짜-시각>/`에 복사합니다. NEMESIS root 명령을 씁니다.
- `drive.csv`에는 **이동 경로가 그대로 남습니다.** 파일을 공유할 때 주의하고, 필요 없으면 **로그 삭제**를 누르세요.
- 앱을 제거하면 차에 남은 로그도 지워집니다. 필요하면 먼저 USB에 저장하세요.

## 차속을 읽는 방법

1. `tm_hscan_service`의 `getCarSpeed((byte) 0)` — 계기판 표시 속도(km/h)
2. 안 되면 `BCMManager.getSpeed_KMHUnit()` × 0.5

둘 다 실패하면 화면에 "차속을 읽을 수 없음"이 나오고, 이유는 `event.log`에 남습니다.

## 빌드

```sh
export PLATFORM_JAR=/path/to/android.jar      # API 19 이상
export D8_JAR=/path/to/build-tools/lib/d8.jar
bash tests/run.sh                             # PC 시험
bash app/build.sh
python3 tools/package_release.py              # dist/ 에 NEMESIS·USB ZIP
```

버전을 올릴 때는 `app/AndroidManifest.xml`과 `package/NEMESIS.data`를 함께 고칩니다.

### GitHub 에 올리기 (Windows)

- `deploy.bat`: 바뀐 파일을 커밋하고 푸시합니다.
- `deploy.bat -Release`: 푸시한 뒤 릴리스를 만들고 `dist`의 ZIP 두 개를 올립니다. GitHub CLI(`gh`)가 필요합니다.

### 서명 키

`app/release.keystore`로 서명합니다. **git에 올라가지 않으니 따로 보관하세요.** 키를 잃으면 설치된 앱을 그대로 업데이트할 수 없습니다.

## 소스

| 파일(`app/src/…/safedrivecarsender/`) | 하는 일 |
| --- | --- |
| `SenderService.java` | 0.2초 주기 작업, 상태 변화 기록 |
| `CarLocationReader.java` | LocationManager에서 위치 받기 |
| `AltitudeFilter.java` | 위성이 부족할 때 나오는 고도 0 걸러 내기 |
| `VehicleSpeedReader.java` | 차속 읽기 |
| `HotspotNetwork.java` | 핫스팟 주소와 붙은 폰 찾기 |
| `PhoneSender.java`, `CarPacket.java` | UDP 전송, 수신 확인, JSON 만들기 |
| `SenderLog.java`, `UsbLogSaver.java` | 로그, USB 저장 |
| `MainActivity.java` | 화면 |
