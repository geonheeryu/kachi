import type { ComponentProps } from 'react'

const STYLES = {
  primary: 'bg-accent text-on-accent hover:opacity-90',
  plain: 'border border-line bg-surface text-ink hover:border-muted',
  danger: 'border border-danger text-danger hover:bg-danger/10',
}

/** 화면 공통 버튼. */
export function Button({
  look = 'plain',
  className = '',
  type = 'button',
  ...props
}: ComponentProps<'button'> & { look?: keyof typeof STYLES }) {
  return (
    <button
      type={type}
      className={`min-h-10 rounded-md px-4 text-sm font-medium whitespace-nowrap disabled:opacity-50 ${STYLES[look]} ${className}`}
      {...props}
    />
  )
}
