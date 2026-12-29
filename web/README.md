# web

사용자가 쓰는 웹 화면이다. React와 TypeScript로 쓰고, 정적 파일로 빌드한다.

## 실행

Node.js와 Google Chrome이 필요하다([docs/user-intervention.md](../docs/user-intervention.md) 10번).

```sh
cd web
npm ci          # 처음 한 번, package-lock.json이 바뀐 뒤
npm run dev     # http://localhost:5173
```

## 검사

```sh
./gradlew :web:test       # 빌드, 타입 검사, lint, 브라우저 시험
```

`./gradlew test`에도 포함된다.
