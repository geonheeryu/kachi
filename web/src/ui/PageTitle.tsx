/** 화면의 제목과 한 문장 설명. */
export function PageTitle({ title, children }: { title: string; children: string }) {
  return (
    <div className="mb-6 flex flex-col gap-1">
      <h1 className="text-2xl font-bold tracking-tight">{title}</h1>
      <p className="text-sm text-muted">{children}</p>
    </div>
  )
}
