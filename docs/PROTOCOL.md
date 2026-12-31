# 전송 형식

차(헤드유닛)가 차량 핫스팟에 연결된 휴대폰의 **UDP 7726** 포트로 JSON을 보냅니다. 한 패킷이 JSON 하나이고, 0.2초마다 보냅니다.

```json
{"type":"safedrive-car","version":1,"session":"a99cbff9","seq":45,"sentAtMs":1798432200000,
 "gpsValid":true,"latitude":37.5666251,"longitude":126.9779692,"altitudeM":38.2,"accuracyM":4.0,
 "bearingDeg":91.2,"gpsSpeedKmh":61.2,"gpsFixTimeMs":1798432199500,"gpsAgeMs":500,
 "satellitesUsed":9,"positionTrusted":true,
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
| `altitudeM` | LocationManager가 준 고도(m). 없거나 위성이 4개 미만이면 `null`. 0은 위성 4개 이상으로 5초 넘게 이어질 때만 보냅니다 |
| `accuracyM`, `bearingDeg`, `gpsSpeedKmh` | 오차 반경(m), 진행 방향(도), GPS 속도(km/h). 없으면 `null`. 헤드유닛은 추정한 위치도 오차를 3m로 알려 주므로, `accuracyM`으로 위치를 믿을지 정하면 안 됩니다 |
| `gpsFixTimeMs`, `gpsAgeMs` | GPS 시각, 위치를 받은 뒤 지난 시간(ms) |
| `satellitesUsed` | 위치 계산에 쓰인 위성 수. 모르면 `null`. 4개 미만이면 헤드유닛이 추정한 위치입니다 (1.0.6부터) |
| `positionTrusted` | 위치를 믿어도 되면 `true` (1.0.6부터). 아래 설명 참고 |
| `speedValid`, `speedKmh` | 차속(km/h). 못 읽으면 `false`, `null`. `hscan`은 실제보다 높게 나옵니다. 아래 설명 참고 |
| `speedSource` | `hscan`(계기판 표시 속도) 또는 `bcm`(`hscan`을 못 읽을 때 쓰는 예비 속도) |

## `positionTrusted`

지하에서 출발하면 헤드유닛의 위치가 수백 m 틀린 채로 가다가 한 번에 바로잡힙니다(실차 기록 329m, 519m). 그동안에도 `gpsValid`는 `true`, `accuracyM`은 3입니다.

- 서비스가 시작되면 `false`입니다. 위성 6개 이상, 또는 위치가 바로잡힌 뒤 위성 4개 이상이 5초 이어지면 `true`가 됩니다.
- 터널에서는 잘 맞으므로 위성이 부족해도 3분까지 `true`를 유지합니다.
- 위치가 100m 넘게 갑자기 옮겨지면 `false`가 되고 다시 확인합니다.

지도나 내비게이션에 위치를 넣을 때는 `true`인지 확인하세요. 차속은 이 값과 관계없이 쓸 수 있습니다.

## `speedKmh`와 실제 속도

`hscan`은 계기판에 표시되는 속도라 실제보다 높게 나옵니다. 2026-12-31 주행에서 이 속도로 셈한 거리는 6.67km, 주행거리계는 6.3km로 약 6% 높았습니다. 차는 이 값을 보정하지 않고 읽은 그대로 보냅니다.

실제 속도가 필요하면 `gpsSpeedKmh`와 함께 쓰세요. `gpsSpeedKmh`는 차속보다 조금 늦게 따라오고, 위성이 부족하면 추정한 값일 수 있습니다(`satellitesUsed` 확인).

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
