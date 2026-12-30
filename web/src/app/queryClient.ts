import { MutationCache, QueryCache, QueryClient } from '@tanstack/react-query'
import { ApiError, forgetCsrfToken } from '../api/client'
import { meKey } from '../features/me/queries'

/**
 * 화면 전체가 함께 쓰는 query client를 만드는 함수.
 *
 * 쓰던 중에 세션이 끝나면 받아 둔 데이터를 모두 지우고 [onSessionExpired]를 부른다.
 */
export function createAppQueryClient(onSessionExpired: () => void): QueryClient {
  const handleError = (error: Error): void => {
    const wasLoggedIn = queryClient.getQueryData(meKey) !== undefined
    if (error instanceof ApiError && error.status === 401 && wasLoggedIn) {
      forgetCsrfToken()
      onSessionExpired()
      queryClient.clear()
    }
  }

  const queryClient = new QueryClient({
    queryCache: new QueryCache({ onError: handleError }),
    mutationCache: new MutationCache({ onError: handleError }),
    defaultOptions: {
      // 인터넷이 끊긴 동안 요청을 멈춰 두지 않고 바로 실패로 알리는 설정
      mutations: { networkMode: 'always' },
      queries: {
        networkMode: 'always',
        refetchOnReconnect: true,
        staleTime: 30_000,
        retry: (count, error) => count < 2 && !(error instanceof ApiError && error.status >= 400 && error.status < 500),
      },
    },
  })
  return queryClient
}
