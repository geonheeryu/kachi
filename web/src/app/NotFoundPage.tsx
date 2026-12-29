import { Link } from 'react-router'

/** 없는 주소로 들어왔을 때의 화면. */
export function NotFoundPage() {
  return (
    <main className="mx-auto flex max-w-sm flex-col gap-4 px-4 py-24 text-center">
      <h1 className="text-xl font-bold">없는 페이지입니다</h1>
      <Link to="/" className="font-medium text-accent underline">
        처음으로 가기
      </Link>
    </main>
  )
}
