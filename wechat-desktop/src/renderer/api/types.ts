/** 前端 DTO：与后端 UserSearchVO 对应 */
export interface UserSearchVO {
  userId: number;
  account: string;
  nickname: string;
  avatar?: string;
  relationStatus: 'NONE' | 'FRIEND' | 'PENDING_SENT' | 'PENDING_RECEIVED';
}