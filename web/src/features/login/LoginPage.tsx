import { useSearchParams } from 'react-router'

const PROVIDERS = [
  { id: 'google', label: 'Google로 계속하기', style: 'border border-line bg-white text-[#1f1f1f]' },
  { id: 'kakao', label: '카카오로 계속하기', style: 'bg-[#fee500] text-[#191600]' },
  { id: 'naver', label: '네이버로 계속하기', style: 'bg-[#03a94d] text-white' },
]

const REASONS = new Map([
  ['cancelled', '로그인을 취소했습니다.'],
  ['email_in_use', '이 이메일은 다른 로그인 방법으로 이미 가입했습니다. 처음 가입한 방법으로 로그인해 주세요.'],
  ['email_unverified', '이메일을 확인할 수 없는 계정입니다. 다른 로그인 방법을 골라 주세요.'],
  ['session_expired', '로그인이 끝났습니다. 다시 로그인해 주세요.'],
])

const UNKNOWN_REASON = '로그인하지 못했습니다. 다시 시도해 주세요.'

/** 소셜 로그인을 고르는 화면. 가입과 로그인이 같은 버튼이다. */
export function LoginPage() {
  const [params] = useSearchParams()
  const error = params.get('error')

  return (
    <main className="mx-auto flex min-h-dvh max-w-sm flex-col justify-center gap-8 px-4 py-10">
      <div className="flex flex-col gap-2">
        <h1 className="text-3xl font-bold tracking-tight text-accent">kachi</h1>
        <p className="text-muted">키워드를 등록하면 새 소식을 요약해 Slack이나 Discord로 보내 드립니다.</p>
      </div>
      {error !== null && (
        <p role="alert" className="rounded-md border border-danger/40 px-4 py-3 text-sm text-danger">
          {REASONS.get(error) ?? UNKNOWN_REASON}
        </p>
      )}
      <div className="flex flex-col gap-3">
        {PROVIDERS.map(({ id, label, style }) => (
          // 화면 안의 이동이 아니라 서버로 가는 이동이라 Link를 쓰지 않는다.
          <a
            key={id}
            href={`/oauth2/authorization/${id}`}
            className={`flex min-h-12 items-center justify-center rounded-md font-medium ${style}`}
          >
            {label}
          </a>
        ))}
      </div>
      <p className="text-sm text-muted">네이버는 @naver.com 주소를 쓰는 계정만 가입할 수 있습니다.</p>
    </main>
  )
}
