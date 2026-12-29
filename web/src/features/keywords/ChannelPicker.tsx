import type { Channel } from '../../api/types'
import { CHANNEL_NAMES } from '../channels/channels'

/** 연결한 채널 가운데 알림을 받을 곳을 고르는 체크박스. */
export function ChannelPicker({
  connected,
  selected,
  disabled,
  onChange,
}: {
  connected: Channel[]
  selected: Channel[]
  disabled: boolean
  onChange: (channels: Channel[]) => void
}) {
  return (
    <fieldset disabled={disabled} className="flex flex-wrap items-center gap-x-5 gap-y-2">
      <legend className="float-left mr-4 text-sm text-muted">받을 채널</legend>
      {connected.map((channel) => (
        <label key={channel} className="flex min-h-8 items-center gap-2 text-sm font-medium">
          <input
            type="checkbox"
            className="size-4 accent-accent"
            checked={selected.includes(channel)}
            onChange={(event) =>
              onChange(event.target.checked ? [...selected, channel] : selected.filter((it) => it !== channel))
            }
          />
          {CHANNEL_NAMES[channel]}
        </label>
      ))}
    </fieldset>
  )
}
