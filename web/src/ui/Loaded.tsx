import type { ReactNode } from 'react'
import { LoadError } from './LoadError'
import { Loading } from './Loading'

/**
 * 조회한 데이터가 있어야 그릴 수 있는 자리.
 *
 * 데이터를 한 번 받은 뒤에는 다시 조회하다가 실패해도 그대로 둔다. 화면을 내리면 입력하던 글이 사라진다.
 */
export function Loaded<T>({
  query,
  children,
}: {
  query: { data: T | undefined; isPending: boolean; error: unknown; refetch: () => unknown }
  children: (data: T) => ReactNode
}) {
  if (query.data !== undefined) return children(query.data)
  return query.isPending ? <Loading /> : <LoadError query={query} />
}
