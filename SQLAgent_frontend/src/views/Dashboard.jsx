import React, { useState } from 'react'
import { Link } from 'react-router-dom'
import { Logo } from '../components/Icons'
import ThemeToggle from '../components/ThemeToggle'
import { useAnalytics } from '../api/analytics'
import { fmt, tokenTotal, stamp, splitTotal } from '../utils/analytics'
import UsageExplorer from '../components/UsageExplorer'
import '../styles/dashboard.css'

const ranges = [[7, '近 7 天'], [14, '近 14 天'], [0, '全部采集期']]
const series = { activeUsers: '日活用户', tokens: '已确认 Token', searches: '知识库检索' }

function Card({ label, value, note, emphasis }) {
  return <section className={`da-card ${emphasis ? 'da-emphasis' : ''}`}>
    <h2>{label}</h2><strong>{value}</strong><p>{note}</p>
  </section>
}

function Trend({ overview }) {
  const [metric, setMetric] = useState('activeUsers')
  const [offset, setOffset] = useState(0)
  const end = Math.max(1, overview.trend.length - offset)
  const days = overview.trend.slice(Math.max(0, end - 14), end)
  const values = days.map(d => d.stats == null || (metric === 'tokens' && tokenTotal(d.stats) === '—') ? null : d.stats[metric])
  const max = Math.max(1, ...values.map(v => v ?? 0))
  const label = (d, i) => !d.stats ? '未采集' : values[i] == null ? '用量未知' : fmt(values[i])
  return <section className="da-panel da-trend">
    <div className="da-section-head"><div><p className="da-kicker">DAILY ACTIVITY</p><h2>每日趋势</h2></div>
      <label className="da-metric-select"><span className="sr-only">趋势指标</span><select value={metric} onChange={e => setMetric(e.target.value)}>
        {Object.entries(series).map(([v, text]) => <option key={v} value={v}>{text}</option>)}
      </select></label></div>
    <p className="da-note">{days[0]?.date} 至 {days.at(-1)?.date} · {series[metric]}</p>
    <div className="da-plot" role="img" aria-label={`${series[metric]}柱状图；精确数值可在下方每日明细查看`}>
      {days.map((d, i) => <div key={d.date} className={`da-bar-slot ${values[i] == null ? 'not-tracked' : ''}`}
        title={`${d.date} · ${series[metric]}：${label(d, i)}`}>
        <span className="da-bar" style={{height: values[i] == null || values[i] === 0 ? '2px' : `${Math.max(2, values[i] / max * 96)}%`}}>
          {metric === 'tokens' && d.stats?.tokens > 0 && d.stats.promptTokens != null && d.stats.completionTokens != null &&
            d.stats.promptTokens + d.stats.completionTokens === d.stats.tokens &&
            <i className="da-bar-output" style={{height: `${100 * d.stats.completionTokens / d.stats.tokens}%`}} />}
        </span>
      </div>)}
    </div>
    <div className="da-axis"><span>{days[0]?.date?.slice(5)}</span><span>峰值 {values.some(v => v != null) ? fmt(Math.max(...values.filter(v => v != null))) : '—'}</span><span>{days.at(-1)?.date?.slice(5)}</span></div>
    {metric === 'tokens' && <p className="da-note da-key"><span>输入</span><span>输出</span> 拆分缺失时仅绘制已确认总量</p>}
    <details className="da-days"><summary>查看每日明细</summary><div className="da-scroll"><table><thead><tr>
      <th>上海日期</th><th>日活</th><th>活跃会话</th><th>已确认 Token</th><th>输入 / 输出</th><th>未知调用</th><th>检索次数</th>
    </tr></thead><tbody>{days.map(d => <tr key={d.date}><th>{d.date}</th>{d.stats ? <>
      <td>{fmt(d.stats.activeUsers)}</td><td>{fmt(d.stats.sessions)}</td><td>{tokenTotal(d.stats)}</td><td>{splitTotal(d.stats, 'prompt')} / {splitTotal(d.stats, 'completion')}</td><td>{fmt(d.stats.unknownCalls)}</td><td>{fmt(d.stats.searches)}</td>
    </> : <td colSpan="6">采集前，无历史数据</td>}</tr>)}</tbody></table></div></details>
    {overview.trend.length > 14 && <div className="da-pager"><button disabled={end <= 14} onClick={() => setOffset(offset + 14)}>更早日期</button><button disabled={!offset} onClick={() => setOffset(Math.max(0, offset - 14))}>更近日期</button></div>}
  </section>
}

function Retrieval({ stats }) {
  const pending = stats.searches - stats.hits - stats.misses - stats.failedSearches
  return <section className="da-panel"><p className="da-kicker">RETRIEVAL · ZHIPU</p><h2>智谱知识库</h2>
    <div className="da-search-count"><strong>{fmt(stats.searches)}</strong><span>次实际检索</span></div>
    <dl className="da-facts">{[['命中',stats.hits], ['未命中',stats.misses], ['失败',stats.failedSearches], ['未收到结果',pending], ['返回片段',stats.fragments]].map(([s,v]) =>
      <div key={s}><dt>{s}</dt><dd>{fmt(v)}</dd></div>)}</dl><p className="da-note">这里只统计检索。交给 DeepSeek 的片段包含在其输入用量中，不另算一份 Token。</p>
  </section>
}

export default function Dashboard() {
  const [days, setDays] = useState(7)
  const [revision, setRevision] = useState(0)
  const { data, error } = useAnalytics(`overview?days=${days}`, revision)
  const refresh = () => setRevision(r => r + 1)
  return <main className="da-page">
    <header className="da-nav"><div className="da-brand"><Logo size={26} /><b>SQL Agent</b><span> / 管理中心</span></div>
      <div className="da-actions"><Link to="/chat">返回工作台</Link><ThemeToggle /></div></header>
    <div className="da-main">
      <div className="da-title"><div><p className="da-kicker">ADMIN ANALYTICS</p><h1>数据看板</h1>
        <p>查看所有账号的活跃情况、模型用量与知识库检索。</p></div>
        <div className="da-actions"><div className="da-switch" role="group" aria-label="统计区间">{ranges.map(([v,t]) =>
          <button type="button" aria-pressed={days === v} key={v} onClick={() => setDays(v)}>{t}</button>)}</div>
          <button className="da-btn" onClick={refresh}>刷新</button></div></div>
      {error ? <p className="da-notice" role="alert">{error} <button onClick={refresh}>重试</button></p> : !data ? <p role="status" className="da-notice">正在读取统计…</p> : <>
        <aside className="da-notice">采集开始：<b>{stamp(data.trackingSince)}</b>（北京时间）。上线前不补算；首日仅含开始采集后的活动。删除会话不影响已采集数据。</aside>
        <div className="da-cards">
          <Card label="注册账号" value={fmt(data.accounts)} note={`管理员 ${fmt(data.admins)} · 普通用户 ${fmt(data.ordinaryUsers)}`} />
          <Card label="今日日活" value={fmt(data.todayDau)} note={`上海自然日 · 区间去重用户 ${fmt(data.period.activeUsers)}`} />
          <Card label="区间活跃会话" value={fmt(data.period.sessions)} note={`${fmt(data.period.turns)} 条已接收用户消息`} />
          <Card emphasis label="DeepSeek 已确认 Token" value={tokenTotal(data.period)} note={`区间 ${fmt(data.period.confirmedCalls)} 次有回执 · ${fmt(data.period.unknownCalls)} 次用量未知`} />
        </div>
        <p className="da-ledger-line">采集以来：<b>{tokenTotal(data.tracked)}</b> 个已确认 Token · {fmt(data.tracked.unknownCalls)} 次用量未知 · {fmt(data.tracked.duplicateCalls)} 次重复回执未计入。统计包含管理员，不含本地估算。</p>
        <div className="da-charts"><Trend key={days} overview={data} /><Retrieval stats={data.period} /></div>
        <UsageExplorer key={days} days={days} revision={revision} onRetry={refresh} />
      </>}
    </div>
  </main>
}
