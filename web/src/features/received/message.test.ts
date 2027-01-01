import { describe, expect, it } from 'vitest'
import { splitMessage } from './message'

describe('splitMessage', () => {
  it('첫 문단을 제목으로 나누고 나머지 문단은 그대로 둔다', () => {
    expect(splitMessage('[환율] 원화 강세\n\n원화가 올랐다.\n이유는 셋이다.\n\n감성 긍정 · 기사 3건')).toEqual({
      title: '[환율] 원화 강세',
      content: '원화가 올랐다.\n이유는 셋이다.\n\n감성 긍정 · 기사 3건',
    })
  })

  it('문단이 하나면 펼칠 내용이 없다', () => {
    expect(splitMessage('점검 안내')).toEqual({ title: '점검 안내', content: '' })
  })
})
