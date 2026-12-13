// A missing provider total must never look like a confirmed zero.
export const fmt = value => value == null ? '—' : Number(value).toLocaleString('zh-CN')
export const tokenTotal = stats => !stats || (!stats.confirmedCalls && stats.unknownCalls) ? '—' : fmt(stats.tokens)
export const stamp = value => value ? String(value).replace('T', ' ').slice(0, 19) : '—'
export const modeText = { AUTO: '自动', REQUIRED: '本次必查', OFF: '关闭' }
export const stateText = { ACCEPTED: '已接收', COMPLETED: '已完成', INCOMPLETE: '未完成', FAILED: '失败',
  OK: '已响应', HIT: '命中', MISS: '未命中', PENDING: '未收到结果', DUPLICATE: '重复回执 · 不计入' }

export const purposeText = { DECISION: '模型决策', FINAL_ANSWER: '最终回答', RETRIEVAL: '知识库检索', SUMMARY: '滚动摘要', AGENT: '对话 / 工具循环（旧记录，阶段未知）' }
const stops = {
  MODEL_ANSWER: '模型转入最终回答', EVIDENCE_ACCEPTED: '已有片段，模型判断可以作答', NO_MATCH: '未命中可用片段',
  NO_NEW_EVIDENCE: '补查无新增片段', REPEATED_QUERY: '检索问题重复', MISSING_GAP: '补查未指出新缺口',
  KNOWLEDGE_LIMIT: '达到单轮知识库检索上限', KNOWLEDGE_FAILED: '知识库接口失败', TOOL_BUDGET: '工具预算耗尽',
  CONTEXT_BUDGET: '输入空间不足，返回已确认的部分结果', DATABASE_NO_PROGRESS: '连续两轮数据库回读无进展，基于已有证据回答', STEP_BUDGET: '模型决策步数耗尽', REPEATED_TOOL: '重复工具调用被阻止', MODEL_ERROR: '模型调用失败', EMPTY_ANSWER: '模型未返回有效答案',
}
export const stopText = code => code == null ? '未记录' : stops[code] ?? code
export function knowledgeStopText(turn) {
  if (turn.kbStopReason != null) return stopText(turn.kbStopReason)
  if (turn.knowledgeMode === 'OFF') return '已关闭'
  return turn.stopReason != null ? '未调用' : '未记录'
}

export function splitTotal(stats, side) {
  if (!stats.modelCalls) return '0'
  const value = stats[`${side}Tokens`]
  if (value == null) return '—'
  const partial = stats[`${side}Receipts`] < stats.modelCalls - stats.duplicateCalls
  return `${partial ? '≥ ' : ''}${fmt(value)}`
}

export const databaseEvidenceText = turn => `数据库：成功采集 ${fmt(turn.dbEvidenceCount)} 次 · 本地复用 ${fmt(turn.dbReuseCount)} 次`
