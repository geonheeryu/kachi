import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from '../../api/client'
import type { Channel, Subscription } from '../../api/types'
import { bindingsKey } from '../channels/queries'

const subscriptionsKey = ['subscriptions'] as const
const KEYWORDS_PATH = '/api/v1/me/keywords'

/** 내가 등록한 키워드를 최근에 등록한 순으로 조회하는 hook. */
export function useSubscriptions() {
  return useQuery({
    queryKey: subscriptionsKey,
    queryFn: () => request<Subscription[]>('GET', KEYWORDS_PATH),
    select: (subscriptions) =>
      subscriptions.toSorted((a, b) => Date.parse(b.registeredAt) - Date.parse(a.registeredAt)),
  })
}

/** 키워드를 등록하는 hook. */
export function useRegisterKeyword() {
  const refresh = useRefresh()
  return useMutation({
    mutationFn: (body: { name: string; channels: Channel[] }) => request<Subscription>('POST', KEYWORDS_PATH, body),
    ...refresh,
  })
}

/** 키워드의 채널이나 켜짐 상태를 바꾸는 hook. */
export function useUpdateKeyword(id: string) {
  const refresh = useRefresh()
  return useMutation({
    mutationFn: (body: { channels?: Channel[]; enabled?: boolean }) =>
      request<Subscription>('PATCH', `${KEYWORDS_PATH}/${id}`, body),
    ...refresh,
  })
}

/** 키워드를 삭제하는 hook. */
export function useDeleteKeyword(id: string) {
  const refresh = useRefresh()
  return useMutation({
    mutationFn: () => request<void>('DELETE', `${KEYWORDS_PATH}/${id}`),
    ...refresh,
  })
}

/** 키워드를 바꾼 뒤 목록을 다시 받는 mutation 설정을 주는 hook. */
function useRefresh() {
  const queryClient = useQueryClient()
  return {
    onSuccess: () => queryClient.invalidateQueries({ queryKey: subscriptionsKey }),
    // 다른 창에서 바꾼 키워드와 채널로 거부된 요청 (다시 받기를 기다리지 않고 바로 보이는 실패)
    onError: () => {
      void queryClient.invalidateQueries({ queryKey: subscriptionsKey })
      void queryClient.invalidateQueries({ queryKey: bindingsKey })
    },
  }
}
