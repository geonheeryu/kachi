# 059. 인프라 지표는 exporter와 전용 network로 수집

## 배경

ADR 034와 035는 소비 그룹의 lag를 소비하는 서비스가 스스로 내게 했다. 그러면 프로세스가 죽을 때 지표도 사라져, lag가 가장 필요할 때 보이지 않는다. DB와 Redis가 메모리나 연결 부족으로 느려지는 것도 서비스 쪽 지표로는 까닭을 알 수 없다.

Prometheus, Kafka, MongoDB, Qdrant, 추론 서버에는 인증이 없다. 지표를 모으려고 Prometheus를 DB의 network에 붙이면 컨테이너끼리 서로 접속하는 길이 는다.

## 대안 비교

| 안 | 얻는 것 | 잃는 것 |
| --- | --- | --- |
| 제품마다 exporter를 두고, exporter와 Prometheus만 전용 network에 둠(고름) | 소비 프로세스가 죽어도 lag가 보인다. Prometheus를 DB의 network에 붙이지 않는다 | 컨테이너 넷과 MySQL 계정이 는다. broker가 `localhost`만 알려 주고 있어 Kafka에 컨테이너가 접속할 listener를 더해야 한다 |
| exporter와 Prometheus를 서비스의 network에 둠(반려) | network가 하나다 | Prometheus와 인증 없는 DB가 서로 접속할 수 있다 |
| 서비스가 client 지표로 대신함(반려) | 컨테이너가 늘지 않는다 | 서비스가 죽으면 지표가 사라지고, 서버 쪽 까닭이 보이지 않는다 |
| 호스트에 연 포트로 수집(반려) | network를 바꾸지 않는다 | exporter의 포트를 호스트에 열어야 한다. Linux에서는 `127.0.0.1`에만 연 포트에 컨테이너가 접속하지 못한다 |

## 결정

- Kafka, MySQL, MongoDB, Redis는 exporter로, 추론 서버와 Qdrant는 서버가 직접 내는 지표로 모은다.
- 바깥으로 나가지 못하는 전용 network에 Prometheus, exporter, 추론 서버, Qdrant를 둔다.
- Prometheus는 지금의 network에도 남아 서비스 7개를 호스트를 거쳐 읽는다.
- 이 network는 새 경로를 만들지 않을 뿐이고, 호스트에 연 포트로 DB에 접속하는 길은 막지 않는다. 그 포트는 운영 배포에서 private network로 제한한다.
- 감수하는 위험: Prometheus와 exporter가 인증 없는 Qdrant와 추론 서버의 API에 접속할 수 있다. 둘은 지표를 API와 같은 포트로 낸다.
- MySQL의 exporter 계정에는 권한을 주지 않는다. 서버의 상태는 권한 없이 읽힌다.
- Redis의 exporter 계정은 `INFO`와 `PING`만 실행한다.
- 두 계정의 비밀번호는 `.env`로 넣고 기본값을 두지 않는다.
- MongoDB와 Kafka는 인증이 없어 계정을 나누지 않는다. 인증을 켤 때 exporter의 계정도 함께 만든다.
- Redis의 키 이름이나 값을 읽는 옵션은 켜지 않는다. 키에 알림의 `requestId`가 들어 있다.
- 소비 그룹의 lag는 서비스가 내는 값이 아니라 broker에서 읽은 값으로 본다.
- ADR 034와 035가 정한 재시도 중인 레코드의 나이와 DLT 수는 그대로 서비스가 낸다.
