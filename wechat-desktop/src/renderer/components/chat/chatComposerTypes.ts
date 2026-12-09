/** 群聊 @ 提及的候选人（ChatComposer 与调用方共用） */
export interface MentionCandidate {
  userId: number;
  name: string;
  avatar?: string;
}
