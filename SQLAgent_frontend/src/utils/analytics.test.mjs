import assert from 'node:assert/strict'
import test from 'node:test'
import { selectedKnowledgeMode, knowledgeOutcome } from './knowledge.js'
import { databaseEvidenceText, tokenTotal, fmt, splitTotal, knowledgeStopText, stopText, purposeText } from './analytics.js'

test('knowledge selections default to auto, never bleed between sessions, and respect stored OFF', () => {
  assert.equal(selectedKnowledgeMode(null, null), 'AUTO')
  assert.equal(selectedKnowledgeMode({id: 8}, 7), 'AUTO')
  assert.equal(selectedKnowledgeMode({id: 7}, 7), 'REQUIRED')
  assert.equal(selectedKnowledgeMode({id: 7, knowledgeBaseDisabled: true}, 7), 'OFF')
  assert.equal(selectedKnowledgeMode({id: 7}, null), 'AUTO')
})
test('history labels show outcomes, not claims of grounding', () => {
  assert.equal(knowledgeOutcome({knowledgeStatus: 'HIT', knowledgeFragments: 3}), '知识库命中 3 个片段')
  assert.equal(knowledgeOutcome({knowledgeStatus: 'MISS'}), '知识库未命中')
  assert.equal(knowledgeOutcome({knowledgeStatus: 'NOT_USED'}), '本轮未检索知识库')
  assert.equal(knowledgeOutcome({knowledgeStatus: 'FAILED'}), '知识库检索失败')
  assert.equal(knowledgeOutcome({fromKnowledgeBase: false}), '')
})
test('formatting distinguishes absent receipts, explicit zeros, and known subtotals', () => {
  assert.equal(fmt(null), '—'); assert.equal(fmt(0), '0')
  assert.equal(tokenTotal({tokens:0, confirmedCalls:0, unknownCalls:1}), '—')
  assert.equal(tokenTotal({tokens:0, confirmedCalls:1, unknownCalls:0}), '0')
  assert.equal(tokenTotal({tokens:5, confirmedCalls:1, unknownCalls:1}), '5')
})

test('receipt splits label partial coverage and do not invent missing fields', () => {
  assert.equal(splitTotal({modelCalls:2, duplicateCalls:0, promptReceipts:1, promptTokens:7}, 'prompt'), '≥ 7')
  assert.equal(splitTotal({modelCalls:1, duplicateCalls:0, completionReceipts:1, completionTokens:0}, 'completion'), '0')
  assert.equal(splitTotal({modelCalls:1, completionTokens:null}, 'completion'), '—')
})

test('diagnostics distinguish historical unknowns, model choices, budget stops and true zero novelty', () => {
  assert.match(purposeText.AGENT, /旧记录.*未知/)
  assert.equal(purposeText.DECISION, '模型决策'); assert.equal(purposeText.FINAL_ANSWER, '最终回答')
  assert.equal(stopText(null), '未记录'); assert.equal(stopText('TOOL_BUDGET'), '工具预算耗尽')
  assert.equal(knowledgeStopText({ knowledgeMode: 'AUTO' }), '未记录')
  assert.equal(knowledgeStopText({ stopReason: 'MODEL_ANSWER', knowledgeMode: 'AUTO' }), '未调用')
  assert.equal(knowledgeStopText({ knowledgeMode: 'OFF' }), '已关闭')
  assert.equal(knowledgeStopText({ kbStopReason: 'NO_NEW_EVIDENCE' }), '补查无新增片段')
  assert.equal(fmt(null), '—'); assert.equal(fmt(0), '0')
})

test('database replays are local, distinct from acquisitions, and historical unknowns are not zero', () => {
  assert.equal(databaseEvidenceText({}), '数据库：成功采集 — 次 · 本地复用 — 次')
  assert.equal(databaseEvidenceText({dbEvidenceCount: 3, dbReuseCount: 0}), '数据库：成功采集 3 次 · 本地复用 0 次')
  assert.match(stopText('DATABASE_NO_PROGRESS'), /连续两轮数据库回读无进展/)
})
