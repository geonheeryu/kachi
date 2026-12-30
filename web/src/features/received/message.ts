/** 알림 본문을 목록에 보일 첫 문단과 펼쳐서 읽을 나머지로 나누는 함수. */
export function splitMessage(message: string): { title: string; content: string } {
  const [title = '', ...paragraphs] = message.split('\n\n')
  return { title, content: paragraphs.join('\n\n') }
}
