/** 로그인한 사용자. */
export interface Me {
  id: string
  email: string
  nickname: string
  status: string
  role: string
  authProvider: 'GOOGLE' | 'KAKAO' | 'NAVER'
  registeredAt: string
}
