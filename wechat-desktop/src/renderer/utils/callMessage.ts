/**
 * 通话消息（CALL）文案解析与格式化
 *
 * 服务端落库的通话消息内容格式为「呼叫类型 · 通话结果」（已接通时追加「 · 时长」），
 * 例如「语音通话 · 未接听」「语音通话 · 已接通 · 00:23」。
 *
 * 呼叫方向不由内容承载，而是由消息发送方（主叫）推导：
 * 发送方是当前登录用户即「呼出」，否则为「呼入」（spec 5.8.7 / 6.8.3）。
 * 会话列表摘要与消息气泡共用本模块，保证两处口径一致。
 */

const SEPARATOR = ' · ';

export interface CallSummary {
  /** 呼叫类型：语音通话 / 视频通话 */
  typeText: string;
  /** 通话结果：已接通 / 已拒绝 / 已取消 / 未接听 / 忙线 / 异常结束 */
  resultText: string;
  /** 通话时长（仅已接通通话有值） */
  durationText?: string;
}

/** 解析通话消息内容；内容为空时返回 null */
export function parseCallContent(content?: string | null): CallSummary | null {
  if (!content) return null;
  const parts = content
    .split(SEPARATOR)
    .map((p) => p.trim())
    .filter((p) => p !== '');
  if (parts.length === 0) return null;
  return {
    typeText: parts[0],
    resultText: parts[1] ?? '',
    durationText: parts[2] ?? undefined,
  };
}

/** 通话消息文案：呼出语音通话 · 未接听（已接通时带时长） */
export function formatCallText(content: string | undefined, outgoing: boolean): string {
  const direction = outgoing ? '呼出' : '呼入';
  const parsed = parseCallContent(content);
  if (!parsed) return `${direction}通话`;
  const segments: string[] = [parsed.typeText || '通话'];
  if (parsed.resultText) segments.push(parsed.resultText);
  if (parsed.durationText) segments.push(parsed.durationText);
  return `${direction}${segments.join(SEPARATOR)}`;
}

/** 会话列表摘要文案：[通话] 呼出语音通话 · 未接听 */
export function formatCallSummary(content: string | undefined, outgoing: boolean): string {
  return `[通话] ${formatCallText(content, outgoing)}`;
}

/**
 * 会话列表摘要文案（与服务端 ConversationServiceImpl.summaryOf 口径一致）：
 * 通话消息带「[通话]」前缀与呼叫方向，其余类型直接使用消息内容，
 * 内容为空时按消息类型给出占位文案。
 */
export function summarizeMessage(
  msg: { msgType: string; content?: string; senderId: number },
  currentUserId: number,
): string {
  if (msg.msgType === 'CALL') {
    return formatCallSummary(msg.content, msg.senderId === currentUserId);
  }
  if (msg.content && msg.content.trim() !== '') {
    return msg.content;
  }
  switch (msg.msgType) {
    case 'EMOJI':
      return '[表情]';
    case 'VOICE':
      return '[语音]';
    case 'VIDEO':
      return '[视频]';
    case 'FILE':
      return '[文件]';
    case 'MOMENT':
      return '[动态]';
    default:
      return '[消息]';
  }
}
