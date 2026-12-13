export const knowledgeModes = { AUTO: '自动', REQUIRED: '本次必查', OFF: '本会话关闭' }

export function selectedKnowledgeMode(session, requiredSession) {
  if (session?.knowledgeBaseDisabled) return 'OFF'
  return session?.id != null && session.id === requiredSession ? 'REQUIRED' : 'AUTO'
}

export function knowledgeOutcome(message) {
  switch (message.knowledgeStatus) {
    case 'HIT': return `知识库命中 ${message.knowledgeFragments} 个片段`
    case 'MISS': return '知识库未命中'
    case 'FAILED': return '知识库检索失败'
    case 'NOT_USED': return '本轮未检索知识库'
    case 'OFF': return '知识库已关闭 · 未检索'
    default: return message.fromKnowledgeBase ? '知识库曾命中' : '' // historical, not a claimed miss
  }
}
