# 전송 형식

차(헤드유닛)가 차량 핫스팟에 연결된 휴대폰의 **UDP 7726** 포트로 JSON을 보냅니다. 한 패킷이 JSON 하나이고, 0.2초마다 보냅니다.

```json
{"type":"safedrive-car","version":1,"session":"a99cbff9","seq":45,"sentAtMs":1798432200000,
 "gpsValid":true,"latitude":37.5666251,"longitude":126.9779692,"altitudeM":38.2,"accuracyM":4.0,
 "bearingDeg":91.2,"gpsSpeedKmh":61.2,"gpsFixTimeMs":1798432199500,"gpsAgeMs":500,
 "speedValid":true,"speedKmh":62.5,"speedSource":"hscan"}
```

| 항목 | 내용 |
| --- | --- |
| `type`, `version` | 항상 `safedrive-car`, `1`. 다르면 버립니다 |
| `session` | 서비스가 새로 시작될 때마다 바뀌는 값 |
| `seq` | 1부터 늘어나는 순번. `session`이 바뀌면 다시 1부터 시작합니다 |
| `sentAtMs` | 보낸 시각(차의 시계, 1970년 기준 ms) |
| `gpsValid` | 위치를 받은 지 3초 이내면 `true`. `false`면 위치 항목은 모두 `null` |
| `latitude`, `longitude` | 위도·경도(도) |
| `altitudeM` | LocationManager가 준 고도(m). 없으면 `null`. 위성이 부족해 0으로 나온 것도 `null`이며, 0은 위성 4개 이상으로 5초 넘게 이어질 때만 보냅니다 |
| `accuracyM`, `bearingDeg`, `gpsSpeedKmh` | 오차 반경(m), 진행 방향(도), GPS 속도(km/h). 없으면 `null` |
| `gpsFixTimeMs`, `gpsAgeMs` | GPS 시각, 위치를 받은 뒤 지난 시간(ms) |
| `speedValid`, `speedKmh` | 차속(km/h). 못 읽으면 `false`, `null` |
| `speedSource` | `hscan`(계기판 표시 속도) 또는 `bcm` |

## 받는 쪽에서 할 일

1. UDP 7726을 엽니다.
2. `session`이 같고 `seq`가 마지막 값보다 크지 않으면 버립니다. 같은 패킷이 직접 전송과 브로드캐스트로 두 번 올 수 있습니다.
3. `gpsValid`와 `speedValid`를 확인하고 씁니다. 1초 넘게 새 패킷이 없으면 끊긴 것으로 봅니다.
4. (선택) 패킷이 온 주소와 포트로 `SAFEDRIVE_ACK <seq>`를 돌려보냅니다. 차 화면에 "수신 확인"으로 표시됩니다. 1초에 한 번이면 충분합니다.

동작하는 예는 `tools/receive_test.py`입니다.

## 보내는 대상

- 핫스팟에 붙은 폰(ARP 표)에 직접 보내고, 목록에 없는 폰을 위해 브로드캐스트도 1초에 한 번 보냅니다. 붙은 폰을 모르면 매번 브로드캐스트합니다.
- 차가 다른 Wi-Fi에 연결된 상태면 보내지 않습니다.
- 암호화하지 않습니다. 핫스팟 비밀번호를 아는 기기는 위치를 볼 수 있습니다.
