import React, { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { chatApi } from '../api/chat'
import { formatApiError } from '../api/errors'
import MarkdownContent from '../components/MarkdownContent'
import {
  IconAlert,
  IconArrowLeft,
  IconDatabase,
  IconFileText,
  IconLock,
  Logo,
} from '../components/Icons'

function formatDateTime(value) {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return date.toLocaleString('zh-CN', {
    year: 'numeric',
    month: 'long',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  })
}

function SharedResultTable({ rows }) {
  if (!rows?.length) return null
  return (
    <div className="shared-result">
      <div className="result-head">
        <span>SHARED RESULT SET</span>
        <span>{rows.length} ROWS</span>
      </div>
      <div className="table-scroll">
        <table className="sql-result-table">
          <thead>
            <tr>
              {Object.keys(rows[0]).map((column) => (
                <th key={column}>{column}</th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row, index) => (
              <tr key={index}>
                {Object.values(row).map((value, valueIndex) => (
                  <td key={valueIndex}>{String(value)}</td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}

export default function SharedConversation() {
  const { token } = useParams()
  const [conversation, setConversation] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  useEffect(() => {
    const controller = new AbortController()
    setLoading(true)
    setError('')
    chatApi.getPublicShare(token, { signal: controller.signal })
      .then((response) => {
        if (controller.signal.aborted) return
        if (response.data.code !== 200 || !response.data.data) {
          throw new Error(response.data.message || '分享链接不存在或已失效')
        }
        setConversation(response.data.data)
      })
      .catch((requestError) => {
        if (!controller.signal.aborted) {
          setError(formatApiError(requestError, '分享链接不存在或已失效'))
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false)
      })
    return () => controller.abort()
  }, [token])

  return (
    <div className="shared-page">
      <header className="shared-topbar">
        <Link to="/" className="shared-brand" aria-label="SQL Agent 首页">
          <Logo size={28} />
          <span>
            <strong>SQL Agent</strong>
            <small>SHARED CONVERSATION</small>
          </span>
        </Link>
        <span className="shared-readonly">
          <IconLock size={14} />
          只读分享
        </span>
      </header>

      <main className="shared-main">
        {loading && (
          <div className="shared-state" role="status" aria-live="polite">
            <span className="send-progress" aria-hidden="true" />
            <h1>正在打开分享内容</h1>
            <p>正在读取一份只读对话快照。</p>
          </div>
        )}

        {!loading && error && (
          <div className="shared-state is-error" role="alert">
            <span className="shared-state-icon"><IconAlert size={24} /></span>
            <h1>无法查看这份分享</h1>
            <p>{error}</p>
            <Link to="/" className="btn btn-ghost">
              <IconArrowLeft size={15} />
              返回首页
            </Link>
          </div>
        )}

        {!loading && !error && conversation && (
          <>
            <section className="shared-intro">
              <p className="eyebrow">READ-ONLY / PUBLIC SNAPSHOT</p>
              <h1>{conversation.title || '未命名对话'}</h1>
              <div className="shared-meta">
                <span>{formatDateTime(conversation.sharedAt)}</span>
                <span>{conversation.messages?.length || 0} 条消息</span>
                <span>{conversation.viewCount || 1} 次查看</span>
              </div>
              <p>
                这是一份由 SQL Agent 用户选择性分享的对话快照。内容不会继续更新，
                也不包含原账号的其余会话。
              </p>
            </section>

            <div className="shared-transcript">
              {(conversation.messages || []).map((message, index) => {
                const isUser = message.role === 'user'
                return (
                  <article
                    key={message.id || index}
                    className={`shared-message ${isUser ? 'is-user' : 'is-assistant'}`}
                  >
                    <header>
                      <span>{isUser ? '提问者' : 'SQL Agent'}</span>
                      <time>{formatDateTime(message.createTime)}</time>
                    </header>
                    <div className="shared-message-body">
                      {message.attachments?.length > 0 && (
                        <div className="shared-attachments">
                          {message.attachments.map((attachment) => (
                            <span key={attachment.id || attachment.name}>
                              <IconFileText size={13} />
                              {attachment.name}
                            </span>
                          ))}
                        </div>
                      )}
                      <MarkdownContent>{message.content || ''}</MarkdownContent>

                      {message.sqlGenerated && (
                        <div className="sql-block">
                          <div className="sql-head">
                            <span className="sql-head-label">
                              <IconDatabase size={14} />
                              {message.sqlExecutionSuccess == null ? '分享的 SQL' : '本轮最近一次查询'}
                            </span>
                            {message.sqlExecutionSuccess === true && (
                              <span className="sql-status success">
                                <span className="status-dot" />
                                此语句已执行
                              </span>
                            )}
                          </div>
                          <pre><code>{message.sqlGenerated}</code></pre>
                        </div>
                      )}
                      <SharedResultTable rows={message.sqlResults} />
                    </div>
                  </article>
                )
              })}
            </div>

            <section className="shared-end">
              <IconLock size={16} />
              <div>
                <strong>只读快照到此结束</strong>
                <p>如需创建自己的查询工作台，请登录 SQL Agent。</p>
              </div>
              <Link to="/login" className="btn btn-primary">进入工作台</Link>
            </section>
          </>
        )}
      </main>
    </div>
  )
}
