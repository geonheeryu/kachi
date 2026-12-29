import type { Me } from '../../api/types'
import { Button } from '../../ui/Button'
import { ErrorText } from '../../ui/ErrorText'
import { PageTitle } from '../../ui/PageTitle'
import { useLogout, useMe } from './queries'

const PROVIDER_NAMES: Record<Me['authProvider'], string> = { GOOGLE: 'Google', KAKAO: '카카오', NAVER: '네이버' }

const DATE = new Intl.DateTimeFormat('ko-KR', { dateStyle: 'long' })

/** 내 계정 정보와 로그아웃 화면. */
export function MePage() {
  const { data: me } = useMe()
  const logout = useLogout()
  if (me === undefined) return null

  const rows = [
    ['이름', me.nickname],
    ['이메일', me.email],
    ['로그인 방법', PROVIDER_NAMES[me.authProvider]],
    ['가입한 날', DATE.format(new Date(me.registeredAt))],
  ]

  return (
    <>
      <PageTitle title="내 정보">가입한 계정의 정보입니다.</PageTitle>
      <dl className="mb-6 divide-y divide-line rounded-lg border border-line bg-surface">
        {rows.map(([label, value]) => (
          <div key={label} className="flex flex-wrap gap-x-6 gap-y-1 px-5 py-4">
            <dt className="w-28 text-sm text-muted">{label}</dt>
            <dd className="font-medium">{value}</dd>
          </div>
        ))}
      </dl>
      <div className="flex items-center gap-4">
        <Button disabled={logout.isPending} onClick={() => logout.mutate()}>
          로그아웃
        </Button>
        <ErrorText error={logout.error} />
      </div>
    </>
  )
}
