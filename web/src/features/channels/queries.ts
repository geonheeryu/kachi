import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from '../../api/client'
import type { Channel, ChannelBinding } from '../../api/types'

export const bindingsKey = ['channel-bindings'] as const
const BINDINGS_PATH = '/api/v1/me/channel-bindings'

/** 내 채널의 연결 상태를 조회하는 hook. 한 번도 연결하지 않은 채널은 목록에 없다. */
export function useChannelBindings() {
  return useQuery({ queryKey: bindingsKey, queryFn: () => request<ChannelBinding[]>('GET', BINDINGS_PATH) })
}

/** webhook 주소로 채널을 연결하는 hook. 이미 연결했으면 주소를 바꾼다. */
export function useConnectChannel(channel: Channel) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (webhookUrl: string) => request<ChannelBinding>('PUT', `${BINDINGS_PATH}/${channel}`, { webhookUrl }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: bindingsKey }),
  })
}

/** 채널의 연결을 끊는 hook. */
export function useDisconnectChannel(channel: Channel) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: () => request<void>('DELETE', `${BINDINGS_PATH}/${channel}`),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: bindingsKey }),
    // 다시 받기를 기다리지 않고 바로 보이는 실패
    onError: () => void queryClient.invalidateQueries({ queryKey: bindingsKey }),
  })
}
