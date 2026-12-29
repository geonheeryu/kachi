import { QueryClientProvider } from '@tanstack/react-query'
import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { RouterProvider } from 'react-router/dom'
import { createAppQueryClient } from './app/queryClient'
import { router } from './app/router'
import './index.css'

const queryClient = createAppQueryClient(() => {
  void router.navigate('/login?error=session_expired', { replace: true })
})

const root = document.getElementById('root')
if (root === null) {
  throw new Error('index.html에 #root가 없습니다')
}

createRoot(root).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  </StrictMode>,
)
