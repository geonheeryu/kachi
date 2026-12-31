# web

사용자가 쓰는 웹 화면이다. React와 TypeScript로 쓰고, 정적 파일로 빌드해 [gateway](../gateway/README.md)의 jar에 넣는다.

## 실행

Node.js와 Google Chrome이 필요하다([docs/user-intervention.md](../docs/user-intervention.md) 10번).

```sh
cd web
npm ci          # 처음 한 번, package-lock.json이 바뀐 뒤
npm run dev     # http://localhost:5173. 요청은 http://localhost:8088의 gateway로 넘긴다
npm run dev:fake # gateway 없이 메모리에 데이터를 두는 가짜 gateway로 띄운다
```

## 검사

```sh
./gradlew :web:test       # 빌드, 타입 검사, lint, 단위 시험, 브라우저 시험
```

`./gradlew test`에도 포함된다.
