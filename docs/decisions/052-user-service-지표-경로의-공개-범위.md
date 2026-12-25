# 052. user-service 지표 경로의 공개 범위

> 미구현. 이슈 #174. 지금 동작은 user-service/README.md

## 배경

"서비스 down" 장애 알람은 Prometheus의 `up`을 읽는다. scrape하지 않는 서비스는 꺼져도 알 수 없다. ADR 007은 user-service의 노출을 `/actuator/health`로 제한하고, Prometheus가 들어오면 필요한 endpoint와 보안 정책을 따로 정하기로 했다.

user-service는 외부 사용자의 요청을 받는 공개 API 서비스다. 다른 여섯 서비스와 달리 지표 경로가 공개 API와 같은 포트에 붙는다.

## 결정

user-service는 인증 없이 여는 actuator 경로에 `/actuator/prometheus`를 더한다. `/actuator/health`는 ADR 007대로 열어 두고, 나머지 actuator 경로는 토큰을 요구한다. 외부에 공개하는 배포에서는 이 경로를 앞단의 네트워크가 막는다.

지표의 tag에는 사용자 id와 채널 주소를 넣지 않는다. 요청 지표의 `uri`는 실제 경로가 아니라 URI template이다.

## 견준 안

| 안 | 얻는 것 | 잃는 것 |
| --- | --- | --- |
| 같은 포트에서 인증 없이 연다(채택) | 다른 여섯 서비스와 scrape 방식이 같다. 비밀 값이 늘지 않는다 | 같은 네트워크의 다른 기기가 지표를 읽는다. 외부 공개를 막는 일이 배포 설정에 달렸다 |
| 관리용 포트를 따로 둔다(`management.server.port`) | 공개 API와 지표의 포트가 갈려 방화벽으로 나누기 쉽다 | health의 주소도 바뀌어 스크립트, e2e, 문서의 포트를 고쳐야 한다. 서비스마다 포트가 하나씩 는다 |
| scrape에 토큰을 요구한다 | 같은 네트워크의 기기도 막는다 | Prometheus와 서비스가 나눠 갖는 비밀 값이 는다. 토큰이 어긋나면 서비스가 살아 있어도 "서비스 down"이 울린다 |

## 결과

- 요청 수, 응답 시간, URI template, JVM과 connection pool의 상태가 인증 없이 읽힌다. DB 서버의 주소가 tag로 나올 수 있다.
- 앞단에서 막지 않고 외부에 공개하면 이 값이 인터넷에 열린다.
- ADR 007의 "노출 범위는 `health`로 제한한다"와 "제외한 것"의 `/actuator/prometheus`는 이 결정이 대신한다.
