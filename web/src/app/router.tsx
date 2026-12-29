import { createBrowserRouter, Navigate } from 'react-router'
import { ChannelsPage } from '../features/channels/ChannelsPage'
import { LoginPage } from '../features/login/LoginPage'
import { MePage } from '../features/me/MePage'
import { AppLayout } from './AppLayout'
import { NotFoundPage } from './NotFoundPage'

export const router = createBrowserRouter([
  { path: '/login', element: <LoginPage /> },
  {
    element: <AppLayout />,
    children: [
      { index: true, element: <Navigate to="/channels" replace /> },
      { path: 'channels', element: <ChannelsPage /> },
      { path: 'me', element: <MePage /> },
    ],
  },
  { path: '*', element: <NotFoundPage /> },
])
