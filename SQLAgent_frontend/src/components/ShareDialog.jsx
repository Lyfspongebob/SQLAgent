import React, { useEffect, useMemo, useState } from 'react'
import { chatApi } from '../api/chat'
import { formatApiError } from '../api/errors'
import { copyText } from '../utils/clipboard'
import Dialog from './Dialog'
import {
  IconAlert,
  IconCheck,
  IconCopy,
  IconLink,
  IconShare,
} from './Icons'

function displayTime(value) {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  return date.toLocaleString('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  })
}

function messagePreview(content) {
  const text = String(content || '')
    .replace(/[#>*_`~[\]()]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
  return text || '此消息包含附件或结构化结果'
}

function shareUrl(token) {
  return `${window.location.origin}/share/${token}`
}

export default function ShareDialog({
  open,
  session,
  onClose,
  onShared,
  notify,
}) {
  const [step, setStep] = useState('select')
  const [messages, setMessages] = useState([])
  const [selectedIds, setSelectedIds] = useState(() => new Set())
  const [loading, setLoading] = useState(false)
  const [creating, setCreating] = useState(false)
  const [error, setError] = useState('')
  const [createdShare, setCreatedShare] = useState(null)

  useEffect(() => {
    if (!open || !session?.id) return undefined
    const controller = new AbortController()
    setStep('select')
    setMessages([])
    setSelectedIds(new Set())
    setCreatedShare(null)
    setError('')
    setLoading(true)

    chatApi.getHistory(session.id, { signal: controller.signal })
      .then((response) => {
        if (controller.signal.aborted) return
        if (response.data.code !== 200) {
          throw new Error(response.data.message || '加载会话内容失败')
        }
        const history = response.data.data || []
        setMessages(history)
        setSelectedIds(new Set(history.map((message) => message.id)))
      })
      .catch((requestError) => {
        if (controller.signal.aborted) return
        setError(formatApiError(requestError, '加载会话内容失败'))
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false)
      })

    return () => controller.abort()
  }, [open, session?.id])

  const allSelected = messages.length > 0 &&
    messages.every((message) => selectedIds.has(message.id))
  const selectedCount = selectedIds.size
  const url = createdShare?.token ? shareUrl(createdShare.token) : ''

  const selectedMessages = useMemo(
    () => messages.filter((message) => selectedIds.has(message.id)),
    [messages, selectedIds]
  )

  const toggleMessage = (id) => {
    setSelectedIds((current) => {
      const next = new Set(current)
      if (next.has(id)) next.delete(id)
      else next.add(id)
      return next
    })
  }

  const toggleAll = () => {
    setSelectedIds(
      allSelected ? new Set() : new Set(messages.map((message) => message.id))
    )
  }

  const createShare = async () => {
    if (!session?.id || selectedCount === 0 || creating) return
    setCreating(true)
    setError('')
    try {
      const response = await chatApi.createShare(
        session.id,
        Array.from(selectedIds)
      )
      if (response.data.code !== 200 || !response.data.data?.token) {
        throw new Error(response.data.message || '创建分享链接失败')
      }
      const share = response.data.data
      setCreatedShare(share)
      setStep('success')
      onShared?.(share)
      const copied = await copyText(shareUrl(share.token))
      notify?.(
        copied ? '分享链接已创建并复制' : '分享链接已创建',
        copied ? 'success' : 'info'
      )
    } catch (requestError) {
      setError(formatApiError(requestError, '创建分享链接失败'))
    } finally {
      setCreating(false)
    }
  }

  const handleCopy = async () => {
    if (!url) return
    const copied = await copyText(url)
    notify?.(copied ? '链接已复制' : '复制失败，请手动选择链接', copied ? 'success' : 'error')
  }

  if (!open || !session) return null

  const title = step === 'select'
    ? '分享对话'
    : step === 'confirm'
      ? '创建分享链接'
      : '分享链接已创建'

  const footer = step === 'success' ? (
    <>
      <button type="button" className="btn btn-ghost" onClick={handleCopy}>
        <IconCopy size={15} />
        复制链接
      </button>
      <button type="button" className="btn btn-primary" onClick={onClose}>
        完成
      </button>
    </>
  ) : step === 'confirm' ? (
    <>
      <button
        type="button"
        className="btn btn-ghost"
        onClick={() => setStep('select')}
        disabled={creating}
      >
        返回选择
      </button>
      <button
        type="button"
        className="btn btn-primary"
        onClick={createShare}
        disabled={creating || selectedCount === 0}
      >
        <IconShare size={15} />
        {creating ? '正在创建…' : '创建并复制'}
      </button>
    </>
  ) : (
    <>
      <button type="button" className="btn btn-ghost" onClick={onClose}>
        取消
      </button>
      <button
        type="button"
        className="btn btn-primary"
        onClick={() => setStep('confirm')}
        disabled={loading || selectedCount === 0}
      >
        创建分享链接
      </button>
    </>
  )

  return (
    <Dialog
      onClose={onClose}
      title={title}
      eyebrow="SHARE / SNAPSHOT"
      description={step === 'select'
        ? '选择要公开的对话内容。只有被选中的消息会写入分享快照。'
        : undefined}
      footer={footer}
      size="lg"
      dismissible={!creating}
      className="share-dialog"
    >
      {error && (
        <div className="form-error" role="alert">
          <IconAlert size={15} />
          <span>{error}</span>
        </div>
      )}

      {step === 'select' && (
        <>
          <div className="share-summary-bar">
            <label className="check-control">
              <input
                type="checkbox"
                checked={allSelected}
                onChange={toggleAll}
                disabled={loading || messages.length === 0}
              />
              <span>全选</span>
            </label>
            <span aria-live="polite">
              已选择 {selectedCount} / {messages.length} 条消息
            </span>
          </div>

          {loading ? (
            <div className="dialog-loading" role="status">
              <span className="send-progress" aria-hidden="true" />
              正在读取会话内容…
            </div>
          ) : messages.length === 0 ? (
            <div className="dialog-empty">
              <IconShare size={24} />
              <strong>这个会话还没有可分享的内容</strong>
              <span>发送第一条消息后再创建分享链接。</span>
            </div>
          ) : (
            <div className="share-message-list">
              {messages.map((message, index) => {
                const checked = selectedIds.has(message.id)
                return (
                  <label
                    className={`share-message-option ${checked ? 'is-selected' : ''}`}
                    key={message.id || index}
                  >
                    <input
                      type="checkbox"
                      checked={checked}
                      onChange={() => toggleMessage(message.id)}
                    />
                    <span className="share-message-copy">
                      <span className="share-message-meta">
                        <strong>
                          {message.role === 'user' ? '你' : 'SQL Agent'}
                        </strong>
                        {message.sqlGenerated && <span>SQL</span>}
                        {message.attachments?.length > 0 && (
                          <span>{message.attachments.length} 个附件</span>
                        )}
                        <time>{displayTime(message.createTime)}</time>
                      </span>
                      <span className="share-message-text">
                        {messagePreview(message.content)}
                      </span>
                    </span>
                  </label>
                )
              })}
            </div>
          )}

          <div className="share-privacy-note">
            <IconLink size={15} />
            <span>
              分享链接可被任何获得链接的人查看。请检查正文、SQL 与执行结果中是否包含敏感信息。
            </span>
          </div>
        </>
      )}

      {step === 'confirm' && (
        <div className="share-confirm">
          <div className="share-confirm-icon" aria-hidden="true">
            <IconShare size={24} />
          </div>
          <h3>确认公开这 {selectedCount} 条消息？</h3>
          <p>
            创建后，任何获得链接的人都可以查看所选内容。链接不会自动过期，
            你可以随时在“系统设置 → 数据管理 → 我共享的链接”中删除。
          </p>
          <div className="share-confirm-preview">
            <span>将分享</span>
            <strong>{selectedMessages[0]
              ? messagePreview(selectedMessages[0].content)
              : '所选对话内容'}</strong>
          </div>
        </div>
      )}

      {step === 'success' && createdShare && (
        <div className="share-success">
          <div className="share-success-mark" aria-hidden="true">
            <IconCheck size={26} />
          </div>
          <h3>链接可以使用了</h3>
          <p>
            已创建含 {createdShare.messages?.length || selectedCount} 条消息的只读快照。
            你可以随时停用该链接。
          </p>
          <label className="field share-link-field">
            <span>分享链接</span>
            <div className="share-link-input">
              <input
                className="input"
                value={url}
                readOnly
                onFocus={(event) => event.target.select()}
                aria-label="生成的分享链接"
              />
              <button
                type="button"
                className="btn btn-ghost"
                onClick={handleCopy}
              >
                <IconCopy size={15} />
                复制
              </button>
            </div>
          </label>
        </div>
      )}
    </Dialog>
  )
}
