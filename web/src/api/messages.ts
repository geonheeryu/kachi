import { ApiError } from './client'

const MESSAGES: Record<string, string> = {
  NETWORK: '서버에 연결할 수 없습니다. 인터넷 연결을 확인하고 다시 시도해 주세요.',
  INACTIVE_USER: '사용할 수 없는 계정입니다.',
}

const UNKNOWN_MESSAGE = '처리하지 못했습니다. 잠시 뒤 다시 시도해 주세요.'

/** 오류를 화면에 보일 문장으로 바꾸는 함수. */
export function messageOf(error: unknown): string {
  return (error instanceof ApiError ? MESSAGES[error.code] : undefined) ?? UNKNOWN_MESSAGE
}
