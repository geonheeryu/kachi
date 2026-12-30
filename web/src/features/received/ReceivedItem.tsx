import { useId, useState } from 'react'
import type { ReceivedNotification } from '../../api/types'
import { CHANNEL_NAMES } from '../channels/channels'
import { splitMessage } from './message'

const TIME = new Intl.DateTimeFormat('ko-KR', { dateStyle: 'medium', timeStyle: 'short' })

/** 받은 요약 하나. 제목을 누르면 내용을 펼친다. */
export function ReceivedItem({ notification }: { notification: ReceivedNotification }) {
  const [open, setOpen] = useState(false)
  const contentId = useId()
  const { title, content } = splitMessage(notification.message ?? '내용이 없는 알림입니다.')

  return (
    <li className="flex flex-col gap-2 px-5 py-4">
      <h2 className="font-semibold">
        {content === '' ? (
          title
        ) : (
          <button
            type="button"
            aria-expanded={open}
            aria-controls={contentId}
            onClick={() => setOpen(!open)}
            className="flex w-full items-start justify-between gap-3 text-left hover:text-accent"
          >
            <span className="min-w-0">{title}</span>
            <span aria-hidden="true" className={`text-muted transition-transform motion-reduce:transition-none ${open ? 'rotate-180' : ''}`}>
              ▾
            </span>
          </button>
        )}
      </h2>
      <p className="text-sm text-muted">
        <time dateTime={notification.requestedAt}>{TIME.format(new Date(notification.requestedAt))}</time>
        {' · '}
        {CHANNEL_NAMES[notification.channel]}
      </p>
      {content !== '' && (
        <div id={contentId} hidden={!open} className="pt-1 leading-relaxed whitespace-pre-line">
          {content}
        </div>
      )}
    </li>
  )
}
