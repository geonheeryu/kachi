import { ApiError } from './client'

const MESSAGES = new Map([
  ['NETWORK', '서버에 연결할 수 없습니다. 인터넷 연결을 확인하고 다시 시도해 주세요.'],
  ['DUPLICATE_SUBSCRIPTION', '이미 등록한 키워드입니다.'],
  ['CHANNEL_BINDING_NOT_ACTIVE', '연결이 끊긴 채널이 있습니다. 채널을 다시 연결해 주세요.'],
  ['CHANNEL_BINDING_NOT_FOUND', '이미 연결이 끊긴 채널입니다.'],
  ['INVALID_CHANNEL_ADDRESS', '주소의 형식이 맞지 않습니다. 복사한 주소를 처음부터 끝까지 붙여 넣어 주세요.'],
  ['SUBSCRIPTION_NOT_FOUND', '이미 삭제한 키워드입니다.'],
  ['INACTIVE_USER', '사용할 수 없는 계정입니다.'],
  ['INVALID_REQUEST', '입력한 값을 다시 확인해 주세요.'],
])

const UNKNOWN_MESSAGE = '처리하지 못했습니다. 잠시 뒤 다시 시도해 주세요.'

/** 오류를 화면에 보일 문장으로 바꾸는 함수. */
export function messageOf(error: unknown): string {
  return (error instanceof ApiError ? MESSAGES.get(error.code) : undefined) ?? UNKNOWN_MESSAGE
}
