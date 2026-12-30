import { Navigate, NavLink, Outlet } from 'react-router'
import { ApiError } from '../api/client'
import { useMe } from '../features/me/queries'
import { Loaded } from '../ui/Loaded'

const MENU = [
  { to: '/', label: '키워드' },
  { to: '/received', label: '받은 요약' },
  { to: '/channels', label: '채널' },
  { to: '/me', label: '내 정보' },
]

/** 로그인한 사용자에게만 보이는 화면의 공통 틀. */
export function AppLayout() {
  const me = useMe()

  if (me.error instanceof ApiError && me.error.status === 401) {
    return <Navigate to="/login" replace />
  }

  return (
    <div className="mx-auto flex max-w-3xl flex-col gap-8 px-4 py-6 sm:py-10">
      <header className="flex flex-wrap items-center justify-between gap-x-6 gap-y-3 border-b border-line pb-4">
        <span className="text-xl font-bold tracking-tight text-accent">kachi</span>
        <nav aria-label="주 메뉴" className="flex gap-1">
          {MENU.map(({ to, label }) => (
            <NavLink
              key={to}
              to={to}
              end
              className="rounded-md px-3 py-2 text-sm font-medium text-muted hover:text-ink aria-[current=page]:bg-surface aria-[current=page]:text-ink aria-[current=page]:shadow-xs"
            >
              {label}
            </NavLink>
          ))}
        </nav>
      </header>
      <main><Loaded query={me}>{() => <Outlet />}</Loaded></main>
    </div>
  )
}
