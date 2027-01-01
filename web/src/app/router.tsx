import { createBrowserRouter } from 'react-router'
import { ChannelsPage } from '../features/channels/ChannelsPage'
import { KeywordsPage } from '../features/keywords/KeywordsPage'
import { LoginPage } from '../features/login/LoginPage'
import { MePage } from '../features/me/MePage'
import { ReceivedPage } from '../features/received/ReceivedPage'
import { AppLayout } from './AppLayout'
import { NotFoundPage } from './NotFoundPage'

export const router = createBrowserRouter([
  { path: '/login', element: <LoginPage /> },
  {
    element: <AppLayout />,
    children: [
      { index: true, element: <KeywordsPage /> },
      { path: 'received', element: <ReceivedPage /> },
      { path: 'channels', element: <ChannelsPage /> },
      { path: 'me', element: <MePage /> },
    ],
  },
  { path: '*', element: <NotFoundPage /> },
])
