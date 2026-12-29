import { Button } from './Button'
import { ErrorText } from './ErrorText'

/** 데이터를 받지 못했을 때 까닭과 함께 다시 시도할 수 있게 하는 자리. */
export function LoadError({ query }: { query: { error: unknown; refetch: () => unknown } }) {
  return (
    <div className="flex flex-col items-center gap-4 py-10">
      <ErrorText error={query.error} />
      <Button onClick={() => void query.refetch()}>다시 시도</Button>
    </div>
  )
}
