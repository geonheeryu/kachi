import { useInfiniteQuery } from '@tanstack/react-query'
import { request } from '../../api/client'
import type { ReceivedNotificationPage } from '../../api/types'

const receivedKey = ['received-notifications'] as const
const PAGE_SIZE = 20

function pathOf(cursor: string | null): string {
  const params = new URLSearchParams({ size: String(PAGE_SIZE) })
  if (cursor !== null) params.set('cursor', cursor)
  return `/api/v1/me/notifications?${params}`
}

/** 내가 받은 알림을 최근에 받은 순으로 나눠 조회하는 hook. */
export function useReceivedNotifications() {
  return useInfiniteQuery({
    queryKey: receivedKey,
    queryFn: ({ pageParam }) => request<ReceivedNotificationPage>('GET', pathOf(pageParam)),
    initialPageParam: null as string | null,
    getNextPageParam: (page) => page.nextCursor,
    select: ({ pages }) => pages.flatMap((it) => it.notifications),
  })
}
