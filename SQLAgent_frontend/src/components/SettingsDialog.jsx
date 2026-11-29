import React, { useEffect, useState } from 'react'
import { chatApi } from '../api/chat'
import { formatApiError } from '../api/errors'
import { userApi } from '../api/user'
import { copyText } from '../utils/clipboard'
import { downloadBlob, filenameFromDisposition } from '../utils/download'
import { useTheme } from '../theme/ThemeContext'
import Dialog from './Dialog'
import {
  IconAlert,
  IconArrowLeft,
  IconCheck,
  IconChevronRight,
  IconCopy,
  IconDatabase,
  IconDownload,
  IconLink,
  IconMoon,
  IconMonitor,
  IconSettings,
  IconShield,
  IconSun,
  IconTrash,
  IconUser,
} from './Icons'

const TABS = [
  { id: 'general', label: '通用设置', icon: IconSettings },
  { id: 'account', label: '账号管理', icon: IconUser },
  { id: 'data', label: '数据管理', icon: IconDatabase },
  { id: 'agreements', label: '服务协议', icon: IconShield },
]

const THEME_OPTIONS = [
  { id: 'light', label: '浅色', hint: '明亮清晰', icon: IconSun },
  { id: 'dark', label: '深色', hint: '低光环境', icon: IconMoon },
  { id: 'system', label: '跟随系统', hint: '自动切换', icon: IconMonitor },
]

function formatDate(value) {
  if (!value) return '暂无记录'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return date.toLocaleString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  })
}

function SettingsSubhead({ title, children, onBack }) {
  return (
    <div className="settings-subhead">
      {onBack && (
        <button
          type="button"
          className="settings-back"
          onClick={onBack}
          aria-label="返回数据管理"
        >
          <IconArrowLeft size={17} />
        </button>
      )}
      <div>
        <h3>{title}</h3>
        {children}
      </div>
    </div>
  )
}

export default function SettingsDialog({
  open,
  onClose,
  user,
  onUserUpdated,
  onRequestDeleteAll,
  notify,
}) {
  const { preference, setThemePreference } = useTheme()
  const [activeTab, setActiveTab] = useState('general')
  const [dataView, setDataView] = useState('main')
  const [username, setUsername] = useState(user?.username || '')
  const [nickname, setNickname] = useState(user?.nickname || '')
  const [accountSaving, setAccountSaving] = useState(false)
  const [accountError, setAccountError] = useState('')
  const [shares, setShares] = useState([])
  const [sharesLoading, setSharesLoading] = useState(false)
  const [sharesError, setSharesError] = useState('')
  const [confirmShareId, setConfirmShareId] = useState(null)
  const [exporting, setExporting] = useState(false)

  useEffect(() => {
    if (!open) return
    setActiveTab('general')
    setDataView('main')
    setAccountError('')
    setConfirmShareId(null)
  }, [open])

  useEffect(() => {
    setUsername(user?.username || '')
    setNickname(user?.nickname || '')
  }, [user?.username, user?.nickname])

  useEffect(() => {
    if (!open || activeTab !== 'data') return
    let cancelled = false
    setSharesLoading(true)
    setSharesError('')
    chatApi.getShares()
      .then((response) => {
        if (cancelled) return
        if (response.data.code !== 200) {
          throw new Error(response.data.message || '加载分享链接失败')
        }
        setShares(response.data.data || [])
      })
      .catch((requestError) => {
        if (!cancelled) {
          setSharesError(formatApiError(requestError, '加载分享链接失败'))
        }
      })
      .finally(() => {
        if (!cancelled) setSharesLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [open, activeTab])

  const saveAccount = async (event) => {
    event.preventDefault()
    const normalizedUsername = username.trim()
    const normalizedNickname = nickname.trim()
    if (normalizedUsername.length < 3) {
      setAccountError('用户名至少需要 3 个字符')
      return
    }
    if (normalizedUsername.length > 50) {
      setAccountError('用户名不能超过 50 个字符')
      return
    }
    if (normalizedNickname.length > 50) {
      setAccountError('昵称不能超过 50 个字符')
      return
    }

    setAccountSaving(true)
    setAccountError('')
    try {
      const response = await userApi.updateCurrentUser(
        normalizedUsername,
        normalizedNickname
      )
      if (response.data.code !== 200 || !response.data.data) {
        throw new Error(response.data.message || '保存账号信息失败')
      }
      onUserUpdated?.(response.data.data)
      setUsername(response.data.data.username || '')
      setNickname(response.data.data.nickname || '')
      notify?.('账号信息已更新', 'success')
    } catch (requestError) {
      setAccountError(formatApiError(requestError, '保存账号信息失败'))
    } finally {
      setAccountSaving(false)
    }
  }

  const copyShare = async (share) => {
    const url = `${window.location.origin}/share/${share.token}`
    const copied = await copyText(url)
    notify?.(
      copied ? '分享链接已复制' : '复制失败，请打开链接后再复制',
      copied ? 'success' : 'error'
    )
  }

  const deleteShare = async (shareId) => {
    try {
      const response = await chatApi.deleteShare(shareId)
      if (response.data.code !== 200) {
        throw new Error(response.data.message || '删除分享链接失败')
      }
      setShares((current) => current.filter((share) => share.id !== shareId))
      setConfirmShareId(null)
      notify?.('分享链接已删除，外部访问立即失效', 'success')
    } catch (requestError) {
      setSharesError(formatApiError(requestError, '删除分享链接失败'))
    }
  }

  const exportHistory = async () => {
    if (exporting) return
    setExporting(true)
    try {
      const response = await chatApi.exportHistory()
      const filename = filenameFromDisposition(
        response.headers?.['content-disposition'],
        'sql-agent-history.json'
      )
      downloadBlob(response.data, filename)
      notify?.('历史对话已导出', 'success')
    } catch (requestError) {
      notify?.(formatApiError(requestError, '导出历史对话失败'), 'error')
    } finally {
      setExporting(false)
    }
  }

  if (!open) return null

  return (
    <Dialog
      onClose={onClose}
      title="系统设置"
      eyebrow="PREFERENCES / ACCOUNT / DATA"
      size="xl"
      className="settings-dialog"
    >
      <div className="settings-layout">
        <nav className="settings-nav" role="tablist" aria-label="系统设置分类">
          {TABS.map(({ id, label, icon: Icon }) => (
            <button
              key={id}
              type="button"
              role="tab"
              aria-selected={activeTab === id}
              className={activeTab === id ? 'active' : ''}
              onClick={() => {
                setActiveTab(id)
                setDataView('main')
              }}
            >
              <Icon size={17} />
              <span>{label}</span>
            </button>
          ))}
        </nav>

        <div className="settings-content">
          {activeTab === 'general' && (
            <section className="settings-panel" aria-labelledby="general-title">
              <SettingsSubhead title="界面外观">
                <p id="general-title">设置会保存在当前浏览器，并立即应用。</p>
              </SettingsSubhead>

              <div className="settings-field">
                <div className="settings-field-label">
                  <strong>主题</strong>
                  <span>选择工作台的颜色模式</span>
                </div>
                <div className="theme-choice-grid">
                  {THEME_OPTIONS.map(({ id, label, hint, icon: Icon }) => (
                    <button
                      key={id}
                      type="button"
                      className={`theme-choice ${preference === id ? 'active' : ''}`}
                      onClick={() => setThemePreference(id)}
                      aria-pressed={preference === id}
                    >
                      <Icon size={20} />
                      <span>{label}</span>
                      <small>{hint}</small>
                      {preference === id && (
                        <span className="theme-choice-check">
                          <IconCheck size={13} />
                        </span>
                      )}
                    </button>
                  ))}
                </div>
              </div>

              <div className="settings-field settings-field-row">
                <div className="settings-field-label">
                  <strong>界面语言</strong>
                  <span>当前版本仅开放简体中文</span>
                </div>
                <span className="settings-value">简体中文</span>
              </div>

              <div className="settings-field settings-field-row">
                <div className="settings-field-label">
                  <strong>减少动态效果</strong>
                  <span>自动遵循操作系统的辅助功能设置</span>
                </div>
                <span className="settings-status">
                  <span className="status-dot" />
                  跟随系统
                </span>
              </div>
            </section>
          )}

          {activeTab === 'account' && (
            <section className="settings-panel">
              <SettingsSubhead title="账号信息">
                <p>用户名用于登录，昵称用于工作台展示。</p>
              </SettingsSubhead>

              {accountError && (
                <div className="form-error" role="alert">
                  <IconAlert size={15} />
                  <span>{accountError}</span>
                </div>
              )}

              <form className="settings-account-form" onSubmit={saveAccount}>
                <label className="field">
                  <span>用户名</span>
                  <input
                    className="input"
                    value={username}
                    onChange={(event) => setUsername(event.target.value)}
                    autoComplete="username"
                    maxLength={50}
                    minLength={3}
                    required
                  />
                  <small>3–50 个字符，修改后请使用新用户名登录。</small>
                </label>
                <label className="field">
                  <span>昵称</span>
                  <input
                    className="input"
                    value={nickname}
                    onChange={(event) => setNickname(event.target.value)}
                    autoComplete="nickname"
                    maxLength={50}
                    placeholder="留空时使用用户名"
                  />
                  <small>最多 50 个字符。</small>
                </label>

                <dl className="account-facts">
                  <div>
                    <dt>账号 ID</dt>
                    <dd>{user?.userId || '—'}</dd>
                  </div>
                  <div>
                    <dt>注册时间</dt>
                    <dd>{formatDate(user?.createTime)}</dd>
                  </div>
                </dl>

                <div className="settings-form-actions">
                  <button
                    type="submit"
                    className="btn btn-primary"
                    disabled={accountSaving}
                  >
                    {accountSaving ? '正在保存…' : '保存修改'}
                  </button>
                </div>
              </form>
            </section>
          )}

          {activeTab === 'data' && dataView === 'main' && (
            <section className="settings-panel">
              <SettingsSubhead title="数据管理">
                <p>管理公开分享、导出记录或清理全部会话数据。</p>
              </SettingsSubhead>

              {sharesError && (
                <div className="form-error" role="alert">
                  <IconAlert size={15} />
                  <span>{sharesError}</span>
                </div>
              )}

              <div className="data-settings-list">
                <button
                  type="button"
                  className="data-setting-row"
                  onClick={() => setDataView('shares')}
                >
                  <span className="data-setting-icon"><IconLink size={18} /></span>
                  <span className="data-setting-copy">
                    <strong>我共享的链接</strong>
                    <span>
                      {sharesLoading
                        ? '正在读取分享记录…'
                        : `${shares.length} 条有效分享，可复制或删除`}
                    </span>
                  </span>
                  <IconChevronRight size={17} />
                </button>

                <div className="data-setting-row">
                  <span className="data-setting-icon"><IconDownload size={18} /></span>
                  <span className="data-setting-copy">
                    <strong>导出历史对话</strong>
                    <span>下载包含全部会话、SQL 与执行结果的 JSON 文件。</span>
                  </span>
                  <button
                    type="button"
                    className="btn btn-ghost btn-sm"
                    onClick={exportHistory}
                    disabled={exporting}
                  >
                    {exporting ? '正在生成…' : '导出'}
                  </button>
                </div>

                <div className="data-setting-row is-danger">
                  <span className="data-setting-icon"><IconTrash size={18} /></span>
                  <span className="data-setting-copy">
                    <strong>删除所有对话</strong>
                    <span>永久删除全部会话、消息、附件和关联分享，无法恢复。</span>
                  </span>
                  <button
                    type="button"
                    className="btn btn-danger-ghost btn-sm"
                    onClick={onRequestDeleteAll}
                  >
                    删除
                  </button>
                </div>
              </div>

              <div className="settings-security-note">
                <IconShield size={16} />
                <span>
                  导出文件只在本机生成下载，不会发送到第三方。请妥善保管文件中的
                  SQL 与查询结果。
                </span>
              </div>
            </section>
          )}

          {activeTab === 'data' && dataView === 'shares' && (
            <section className="settings-panel">
              <SettingsSubhead
                title="我共享的链接"
                onBack={() => {
                  setDataView('main')
                  setConfirmShareId(null)
                }}
              >
                <p>删除后，外部访问会立即失效。</p>
              </SettingsSubhead>

              {sharesError && (
                <div className="form-error" role="alert">
                  <IconAlert size={15} />
                  <span>{sharesError}</span>
                </div>
              )}

              {sharesLoading ? (
                <div className="dialog-loading" role="status">
                  <span className="send-progress" aria-hidden="true" />
                  正在读取分享记录…
                </div>
              ) : shares.length === 0 ? (
                <div className="dialog-empty">
                  <IconLink size={24} />
                  <strong>还没有分享链接</strong>
                  <span>在会话菜单中选择“分享”即可创建。</span>
                </div>
              ) : (
                <div className="share-management-list">
                  {shares.map((share) => (
                    <div className="share-management-row" key={share.id}>
                      <div className="share-management-main">
                        <a
                          href={`/share/${share.token}`}
                          target="_blank"
                          rel="noreferrer"
                          title={share.title}
                        >
                          {share.title || '未命名对话'}
                        </a>
                        <span>
                          {share.messageCount} 条消息 · {share.viewCount || 0} 次查看 ·{' '}
                          {formatDate(share.createTime)}
                        </span>
                      </div>
                      {confirmShareId === share.id ? (
                        <div className="share-inline-confirm" role="alert">
                          <span>确认删除？</span>
                          <button
                            type="button"
                            className="btn btn-sm btn-danger"
                            onClick={() => deleteShare(share.id)}
                          >
                            删除
                          </button>
                          <button
                            type="button"
                            className="btn btn-sm btn-ghost"
                            onClick={() => setConfirmShareId(null)}
                          >
                            取消
                          </button>
                        </div>
                      ) : (
                        <div className="share-management-actions">
                          <button
                            type="button"
                            className="icon-button"
                            onClick={() => copyShare(share)}
                            title="复制链接"
                            aria-label={`复制 ${share.title || '对话'} 的分享链接`}
                          >
                            <IconCopy size={16} />
                          </button>
                          <button
                            type="button"
                            className="icon-button is-danger"
                            onClick={() => setConfirmShareId(share.id)}
                            title="删除链接"
                            aria-label={`删除 ${share.title || '对话'} 的分享链接`}
                          >
                            <IconTrash size={16} />
                          </button>
                        </div>
                      )}
                    </div>
                  ))}
                </div>
              )}
            </section>
          )}

          {activeTab === 'agreements' && (
            <section className="settings-panel">
              <SettingsSubhead title="服务协议">
                <p>查看使用本服务时需要了解的权利与数据说明。</p>
              </SettingsSubhead>

              <details className="agreement-card" open>
                <summary>
                  <span>
                    <strong>用户服务协议</strong>
                    <small>版本 1.0 · 2026-11-28</small>
                  </span>
                  <IconChevronRight size={16} />
                </summary>
                <div>
                  <p>
                    你应仅连接拥有合法访问权限的数据源，并对提交的查询、附件与导出内容负责。
                    系统提供只读 SQL 安全校验，但不会替代组织的数据治理与审批流程。
                  </p>
                  <p>
                    分享功能会公开所选消息快照。创建链接前请检查个人信息、凭据、
                    业务数据及其他敏感内容。
                  </p>
                </div>
              </details>

              <details className="agreement-card">
                <summary>
                  <span>
                    <strong>隐私与数据说明</strong>
                    <small>数据处理范围与用户控制</small>
                  </span>
                  <IconChevronRight size={16} />
                </summary>
                <div>
                  <p>
                    会话、消息、反馈和分享快照保存在服务端数据库中，用于提供历史记录、
                    分享与管理能力。你可以在数据管理中导出或删除这些数据。
                  </p>
                  <p>
                    删除全部对话会同步删除关联分享链接。已经下载到本机的导出文件不受影响。
                  </p>
                </div>
              </details>

              <div className="settings-security-note">
                <IconShield size={16} />
                <span>正式对外发布前，请替换为经法务审核的正式协议版本。</span>
              </div>
            </section>
          )}
        </div>
      </div>
    </Dialog>
  )
}
