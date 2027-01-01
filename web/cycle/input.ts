/** 시험을 부른 쪽이 `KACHI_CYCLE_<이름>` 환경변수로 넘긴 값을 읽는 함수. */
export function input(name: 'URL' | 'RESULTS' | 'STATE' | 'EMAIL' | 'WEBHOOK_URL' | 'KEYWORD' | 'SUMMARY_TITLE' | 'SUMMARY_CONTENT'): string {
  const value = process.env[`KACHI_CYCLE_${name}`]
  if (!value) {
    throw new Error(`KACHI_CYCLE_${name}이 없다. ./gradlew :e2e-test:e2eTest로 실행한다.`)
  }
  return value
}
