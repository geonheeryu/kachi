import { messageOf } from '../api/messages'

/** 실패한 요청의 까닭을 알리는 문장. 오류가 없으면 그리지 않는다. */
export function ErrorText({ error }: { error: unknown }) {
  if (error === null || error === undefined) return null
  return (
    <p role="alert" className="text-sm text-danger">
      {messageOf(error)}
    </p>
  )
}
