import React, { useState } from 'react'
import { useAnalytics } from '../api/analytics'
import { databaseEvidenceText, fmt, knowledgeStopText, modeText, purposeText, splitTotal, stamp, stateText, stopText, tokenTotal } from '../utils/analytics'

const levels = ['账号', '会话', '消息轮次', '供应商调用']
const segments = ['users', 'sessions', 'turns', 'calls']

function TokenCell({ stats }) {
  return <><b>{tokenTotal(stats)}</b><small>输入 {splitTotal(stats, 'prompt')} / 输出 {splitTotal(stats, 'completion')}</small>{stats.unknownCalls > 0 && <small>{fmt(stats.unknownCalls)} 次未知</small>}</>
}

function Calls({ items }) {
  return <table><caption className="sr-only">本轮每次实际供应商请求及回执</caption><thead><tr>
    {['供应商 / 用途','开始 / 耗时','状态','输入 / 输出 Token','总 Token','缓存命中 / 未命中','返回 / 可用 / 新增片段','请求标识'].map(h => <th key={h}>{h}</th>)}
  </tr></thead><tbody>{items.map(c => {
    const model = c.provider === 'DEEPSEEK'
    return <tr key={c.id}><th>{model ? 'DeepSeek' : '智谱'}<small>{purposeText[c.purpose] ?? c.purpose}</small>{c.model && <small>{c.model}</small>}</th>
      <td>{stamp(c.startedAt)}<small>{c.elapsedMs == null ? '耗时未知' : `${fmt(c.elapsedMs)} ms`}</small></td>
      <td>{stateText[c.state] ?? c.state}{model && c.totalTokens == null && c.state !== 'DUPLICATE' && <small>用量未知</small>}</td>
      <td>{model ? `${fmt(c.promptTokens)} / ${fmt(c.completionTokens)}` : '不适用'}</td><td>{model ? fmt(c.totalTokens) : '不适用'}</td>
      <td>{model ? `${fmt(c.cacheHitTokens)} / ${fmt(c.cacheMissTokens)}` : '不适用'}</td>
      <td>{model ? '不适用' : <>{fmt(c.fragmentCount)} / {fmt(c.usableFragments)}<small>本次新增：{fmt(c.newFragments)}</small></>}</td>
      <td className="da-id"><small>请求：{c.requestId ?? '未返回'}</small><small>本地：{c.id}</small></td></tr>
  })}</tbody></table>
}

function Rows({ items, level, onSelect }) {
  return <table><caption className="sr-only">{levels[level]}用量明细，所有 Token 列均不含估算</caption><thead><tr>
    {[levels[level], level === 0 ? '账号类型' : level === 1 ? '会话状态' : '执行状态', '区间轮次', 'DeepSeek 调用', '区间已确认 Token', '累计已确认 Token', '区间智谱检索', '明细'].map(h => <th key={h}>{h}</th>)}
  </tr></thead><tbody>{items.map(({item, period, tracked}) => <tr key={item.id}>
    <th>{level === 0 ? item.nickname || item.username : `${levels[level]} #${item.id}`}
      <small>{level === 0 ? `@${item.username} · #${item.id}` : level === 1 ? `开始采集 ${stamp(item.trackedAt)}` : stamp(item.acceptedAt)}</small>
      {level === 0 && <small>注册 {stamp(item.registeredAt)}</small>}</th>
    <td>{level === 0 ? item.role === 'ADMIN' ? '管理员' : '普通用户' : level === 1 ? item.deletedAt ? '已删除' : '保留中' : stateText[item.state] ?? item.state}
      {item.deletedAt && <small>{stamp(item.deletedAt)}</small>}{item.existingSession && <small>上线前会话 · 仅含新活动</small>}
      {level === 2 && <><small>循环：{stopText(item.stopReason)}</small><small>知识库（{modeText[item.knowledgeMode]}）：{knowledgeStopText(item)}</small><small>{databaseEvidenceText(item)}</small></>}</td>
    <td>{fmt(period.turns)}</td><td>{fmt(period.modelCalls)}</td><td><TokenCell stats={period} /></td><td><TokenCell stats={tracked} /></td><td>{fmt(period.searches)}</td>
    <td><button className="da-drill" onClick={() => onSelect(item)}>查看{levels[level + 1]}</button></td>
  </tr>)}</tbody></table>
}

export default function UsageExplorer({ days, revision, onRetry }) {
  const [scope, setScope] = useState([])
  const [query, setQuery] = useState('')
  const [draft, setDraft] = useState('')
  const [page, setPage] = useState(1)
  const level = scope.length
  const path = [...scope.map((el,i) => `${segments[i]}/${el.id}`), segments[level]].join('/')
  const params = new URLSearchParams({ page, size: 15, ...(level < 3 ? {days, q: query} : {}) })
  const { data, error } = useAnalytics(`${path}?${params}`, revision)
  const navigate = next => { setScope(next); setPage(1); setDraft(''); setQuery('') }
  const select = item => navigate([...scope, {id: item.id, label: level === 0 ? `@${item.username}` : `${levels[level]} #${item.id}`}])
  const pages = data ? Math.max(1, Math.ceil(data.total / data.size)) : 1
  return <section className="da-panel da-explorer">
    <div className="da-section-head"><div><p className="da-kicker">USAGE LEDGER</p><h2>用量明细</h2></div></div>
    <nav className="da-crumbs" aria-label="明细层级"><button onClick={() => navigate([])}>所有账号</button>{scope.map((s,i) =>
      <React.Fragment key={s.id}><span aria-hidden="true">/</span><button onClick={() => navigate(scope.slice(0, i+1))}>{s.label}</button></React.Fragment>)}<span>› {levels[level]}列表</span></nav>
    <div className="da-section-head"><p className="da-note">{['含未发消息的账号。选择账号可查看其会话。','含已删除和空会话。区间与累计用量分别展示。','只列所选区间接收的消息；跨日调用归到发起轮次。','每行一次实际请求。新增指本次检索相对同一消息轮次之前的检索，首次出现的不同片段；0 表示已核实没有新增，— 表示未采集或未收到结果。'][level]}</p>
      {level < 3 && <form className="da-filter" onSubmit={e => { e.preventDefault(); setQuery(draft.trim()); setPage(1) }}>
        <input aria-label={`搜索${levels[level]}`} value={draft} maxLength={80} placeholder={level === 0 ? '用户名、昵称或 ID' : `${levels[level]} ID`} onChange={e => setDraft(e.target.value)} />
        <button className="da-btn" type="submit">搜索</button>{query && <button type="button" className="da-drill" onClick={() => {setQuery(''); setDraft(''); setPage(1)}}>清除</button>}</form>}
    </div>
    {error ? <p role="alert" className="da-empty">{error} <button onClick={onRetry}>重试</button></p> : !data ? <p role="status" className="da-empty">正在读取{levels[level]}…</p> : <>
      {level === 3 && data.turn && <p className="da-note"><strong>本轮{stateText[data.turn.state] ?? data.turn.state}</strong> · 工具循环：{stopText(data.turn.stopReason)} · 知识库：{knowledgeStopText(data.turn)} · {databaseEvidenceText(data.turn)}（复用不计作供应商调用）</p>}
      {!data.items.length ? <p className="da-empty">{query ? '没有匹配的记录。' : `没有已采集的${levels[level]}记录。`}</p>
        : <div className="da-scroll" tabIndex={0} aria-label="明细表，可横向滚动">{level === 3 ? <Calls items={data.items} /> : <Rows items={data.items} level={level} onSelect={select} />}</div>}
      <div className="da-pager"><span>共 {fmt(data.total)} 条 · 第 {page} / {pages} 页</span>
        <button disabled={page <= 1} onClick={() => setPage(page - 1)}>上一页</button><button disabled={page >= pages} onClick={() => setPage(page + 1)}>下一页</button></div>
    </>}
  </section>
}
