// 알림 목록·헤더 말풍선에서 같이 쓰는 표시 규칙 (NOTIFY_007, NOTIFY_021)

const MINUTE_MS = 60 * 1000
const HOUR_MS = 60 * MINUTE_MS
const DAY_MS = 24 * HOUR_MS

// 알림 시각을 짧게 보여 준다. 방금 / 12분 전 / 3시간 전 / 어제 / 10.18 / 2025.10.18
// createdAt은 서버가 준 시각 문자열(예: '2026-11-26T14:05:00')
export function formatNotificationTime(createdAt, now = new Date()) {
  const date = new Date(createdAt)
  const elapsed = now - date
  if (elapsed < MINUTE_MS) return '방금'
  if (elapsed < HOUR_MS) return `${Math.floor(elapsed / MINUTE_MS)}분 전`
  if (elapsed < DAY_MS) return `${Math.floor(elapsed / HOUR_MS)}시간 전`
  const yesterday = new Date(now)
  yesterday.setDate(now.getDate() - 1)
  if (date.toDateString() === yesterday.toDateString()) return '어제'
  const monthDay = `${String(date.getMonth() + 1).padStart(2, '0')}.${String(date.getDate()).padStart(2, '0')}`
  return date.getFullYear() === now.getFullYear() ? monthDay : `${date.getFullYear()}.${monthDay}`
}

// 알림을 눌렀을 때 갈 화면. 채팅은 채팅방, 중개 신청은 신청 상세 화면이 없어서 중개사의 신청 목록으로 잇는다 (NOTIFY_022)
// AS는 대상이 같은 AS_REQUEST라 종류로 받는 사람을 나눈다. 접수는 임대인 AS 화면, 답변·상태 변경은 임차인 AS 화면 (NOTIFY_015, NOTIFY_016)
// 관심 매물은 가격 변경·삭제·계약 완료 모두 매물 상세로 잇는다. 삭제·계약된 매물은 상세가 404 안내를 보여 준다 (NOTIFY_020)
// 입주 하자 사진은 임대인의 하자 사진 확인 화면으로 잇는다. 대상은 계약이지만 화면이 아직 계약을 고르지 않아 이동만 한다 (NOTIFY_017)
// 입주 하자 사진 기한 안내는 임차인의 하자 사진 업로드 화면으로 잇는다. 계약은 화면에서 고른다 (NOTIFY_018)
// 다른 종류는 그 알림을 만들 때 이동할 화면을 정한다. 그 전까지는 읽음 처리만 하고 이동하지 않는다
export function getNotificationPath({ type, refType, refId }) {
  if (refType === 'CHAT_ROOM') return `/chats/${refId}`
  if (refType === 'BROKERAGE_REQUEST') return '/agent/requests'
  if (type === 'AS_REQUESTED') return '/care/as'
  if (type === 'AS_ANSWERED') return '/my-home/as'
  if (type === 'FAVORITE_CHANGED') return `/properties/${refId}`
  if (type === 'DEFECT_PHOTO_UPLOADED') return '/care/move-in'
  if (type === 'DEFECT_PHOTO_DEADLINE') return '/my-home/move-in'
  return null
}
