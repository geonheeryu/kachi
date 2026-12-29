import { createBrowserRouter, Navigate } from 'react-router'
import { LoginPage } from '../features/login/LoginPage'
import { MePage } from '../features/me/MePage'
import { AppLayout } from './AppLayout'
import { NotFoundPage } from './NotFoundPage'

export const router = createBrowserRouter([
  { path: '/login', element: <LoginPage /> },
  {
    element: <AppLayout />,
    children: [
      { index: true, element: <Navigate to="/me" replace /> },
      { path: 'me', element: <MePage /> },
    ],
  },
  { path: '*', element: <NotFoundPage /> },
])
