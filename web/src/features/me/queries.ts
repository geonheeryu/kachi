import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router'
import { forgetCsrfToken, request } from '../../api/client'
import type { Me } from '../../api/types'

export const meKey = ['me'] as const

/** 로그인한 사용자를 조회하는 hook. 로그인하지 않았으면 오류의 status가 401이다. */
export function useMe() {
  return useQuery({ queryKey: meKey, queryFn: () => request<Me>('GET', '/api/v1/me') })
}

/** 로그아웃하고 로그인 화면으로 보내는 hook. */
export function useLogout() {
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  return useMutation({
    mutationFn: () => request<void>('POST', '/logout'),
    onSuccess: async () => {
      forgetCsrfToken()
      await navigate('/login', { replace: true })
      queryClient.clear()
    },
  })
}
