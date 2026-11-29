import React, { useEffect, useState } from 'react'
import { chatApi } from '../api/chat'
import { formatApiError } from '../api/errors'
import Dialog from './Dialog'
import {
  IconAlert,
  IconCheck,
  IconHelpCircle,
  IconListChecks,
  IconSend,
  IconShield,
} from './Icons'

const CATEGORIES = [
  { id: 'problem', label: '功能异常' },
  { id: 'suggestion', label: '产品建议' },
  { id: 'experience', label: '使用体验' },
  { id: 'other', label: '其他问题' },
]

const CATEGORY_LABELS = Object.fromEntries(
  CATEGORIES.map((item) => [item.id, item.label])
)

const FAQS = [
  {
    question: '为什么 SQL Agent 无法发送？',
    answer: '启用 SQL Agent 后需要选择一个可用数据源。若连接测试失败，请先到“数据源”页面检查连接配置。',
  },
  {
    question: '分享链接会包含哪些内容？',
    answer: '只会包含你在分享窗口勾选的消息，包括正文、附件元数据、生成 SQL 与已保存的查询结果。',
  },
  {
    question: '如何让分享链接立即失效？',
    answer: '打开“系统设置 → 数据管理 → 我共享的链接”，在对应链接右侧选择删除。',
  },
]

const EMPTY_SUMMARY = {
  total: 0,
  unfinished: 0,
  completed: 0,
  today: 0,
}

function formatDateTime(value) {
  if (!value) return '—'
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

function FeedbackSubmitPanel({
  category,
  setCategory,
  content,
  setContent,
  contact,
  setContact,
  submitting,
  error,
  submitted,
  submit,
  resetForm,
}) {
  return (
    <>
      <section className="help-section" aria-labelledby="help-faq-title">
        <div className="settings-subhead">
          <div>
            <h3 id="help-faq-title">常见问题</h3>
            <p>快速排查常见配置与使用问题。</p>
          </div>
          <IconHelpCircle size={20} />
        </div>
        <div className="faq-list">
          {FAQS.map((item) => (
            <details key={item.question}>
              <summary>{item.question}</summary>
              <p>{item.answer}</p>
            </details>
          ))}
        </div>
      </section>

      <section className="feedback-form-section" aria-labelledby="feedback-form-title">
        <div className="settings-subhead">
          <div>
            <h3 id="feedback-form-title">提交反馈</h3>
            <p>反馈会保存到服务端，由管理员跟进处理。</p>
          </div>
        </div>

        {submitted ? (
          <div className="feedback-success" role="status">
            <span className="feedback-success-mark">
              <IconCheck size={22} />
            </span>
            <strong>反馈已经收到</strong>
            <p>感谢你帮助我们改进。如需继续反馈，可以提交另一条记录。</p>
            <button type="button" className="btn btn-ghost" onClick={resetForm}>
              继续反馈
            </button>
          </div>
        ) : (
          <form className="feedback-form" onSubmit={submit}>
            {error && (
              <div className="form-error" role="alert">
                <IconAlert size={15} />
                <span>{error}</span>
              </div>
            )}

            <fieldset className="feedback-categories">
              <legend>反馈类型</legend>
              <div>
                {CATEGORIES.map((item) => (
                  <label
                    key={item.id}
                    className={category === item.id ? 'active' : ''}
                  >
                    <input
                      type="radio"
                      name="feedback-category"
                      value={item.id}
                      checked={category === item.id}
                      onChange={() => setCategory(item.id)}
                    />
                    <span>{item.label}</span>
                  </label>
                ))}
              </div>
            </fieldset>

            <label className="field">
              <span>问题或建议</span>
              <textarea
                className="input feedback-textarea"
                value={content}
                onChange={(event) => setContent(event.target.value)}
                placeholder="请描述发生了什么、你期待的结果，以及可复现的步骤…"
                maxLength={4000}
                required
              />
              <small>{content.length} / 4000</small>
            </label>

            <label className="field">
              <span>联系方式（可选）</span>
              <input
                className="input"
                value={contact}
                onChange={(event) => setContact(event.target.value)}
                placeholder="邮箱、手机号或内部沟通账号"
                maxLength={120}
              />
              <small>仅用于管理员跟进本条反馈。</small>
            </label>

            <div className="settings-form-actions">
              <button
                type="submit"
                className="btn btn-primary"
                disabled={submitting}
              >
                <IconSend size={15} />
                {submitting ? '正在提交…' : '提交反馈'}
              </button>
            </div>
          </form>
        )}
      </section>
    </>
  )
}

export default function FeedbackDialog({
  open,
  onClose,
  user,
  notify,
  onCompleted,
}) {
  const isAdmin = user?.role === 'ADMIN'
  const [category, setCategory] = useState('suggestion')
  const [content, setContent] = useState('')
  const [contact, setContact] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState('')
  const [submitted, setSubmitted] = useState(false)

  const [statusFilter, setStatusFilter] = useState('UNFINISHED')
  const [categoryFilter, setCategoryFilter] = useState('')
  const [searchInput, setSearchInput] = useState('')
  const [keyword, setKeyword] = useState('')
  const [page, setPage] = useState(0)
  const [refreshKey, setRefreshKey] = useState(0)
  const [adminLoading, setAdminLoading] = useState(false)
  const [adminError, setAdminError] = useState('')
  const [adminPage, setAdminPage] = useState({
    items: [],
    page: 0,
    totalElements: 0,
    totalPages: 0,
    summary: EMPTY_SUMMARY,
  })
  const [selectedIds, setSelectedIds] = useState(new Set())
  const [completionOpen, setCompletionOpen] = useState(false)
  const [resolutionNote, setResolutionNote] = useState('')
  const [completeError, setCompleteError] = useState('')
  const [completing, setCompleting] = useState(false)

  useEffect(() => {
    if (!open) return
    setError('')
    setSubmitted(false)
    if (!isAdmin) return

    setStatusFilter('UNFINISHED')
    setCategoryFilter('')
    setSearchInput('')
    setKeyword('')
    setPage(0)
    setSelectedIds(new Set())
    setCompletionOpen(false)
    setResolutionNote('')
    setCompleteError('')
  }, [open, isAdmin])

  useEffect(() => {
    if (!open || !isAdmin) return undefined

    const controller = new AbortController()
    setAdminLoading(true)
    setAdminError('')
    chatApi.getAdminFeedback(
      {
        status: statusFilter,
        category: categoryFilter,
        keyword,
        page,
        size: 20,
      },
      { signal: controller.signal }
    )
      .then((response) => {
        if (response.data.code !== 200) {
          throw new Error(response.data.message || '加载反馈失败')
        }
        setAdminPage({
          ...response.data.data,
          items: response.data.data?.items || [],
          summary: response.data.data?.summary || EMPTY_SUMMARY,
        })
        setSelectedIds(new Set())
      })
      .catch((requestError) => {
        if (!controller.signal.aborted) {
          setAdminError(formatApiError(requestError, '加载反馈失败'))
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setAdminLoading(false)
        }
      })

    return () => controller.abort()
  }, [
    open,
    isAdmin,
    statusFilter,
    categoryFilter,
    keyword,
    page,
    refreshKey,
  ])

  const submit = async (event) => {
    event.preventDefault()
    if (content.trim().length < 5) {
      setError('请至少输入 5 个字符，帮助我们了解问题。')
      return
    }
    setSubmitting(true)
    setError('')
    try {
      const response = await chatApi.submitFeedback(
        category,
        content.trim(),
        contact.trim()
      )
      if (response.data.code !== 200) {
        throw new Error(response.data.message || '提交反馈失败')
      }
      setSubmitted(true)
      notify?.('反馈已提交，感谢你的帮助', 'success')
    } catch (requestError) {
      setError(formatApiError(requestError, '提交反馈失败'))
    } finally {
      setSubmitting(false)
    }
  }

  const resetForm = () => {
    setContent('')
    setContact('')
    setError('')
    setSubmitted(false)
  }

  const applySearch = (event) => {
    event.preventDefault()
    setKeyword(searchInput.trim())
    setPage(0)
  }

  const changeFilter = (nextFilter) => {
    setStatusFilter(nextFilter)
    setPage(0)
    setSelectedIds(new Set())
  }

  const toggleFeedbackSelection = (feedbackId) => {
    setSelectedIds((current) => {
      const next = new Set(current)
      if (next.has(feedbackId)) {
        next.delete(feedbackId)
      } else {
        next.add(feedbackId)
      }
      return next
    })
  }

  const selectableIds = adminPage.items
    .filter((feedback) => feedback.status === 'OPEN')
    .map((feedback) => feedback.id)
  const allVisibleSelected = selectableIds.length > 0
    && selectableIds.every((feedbackId) => selectedIds.has(feedbackId))

  const toggleAllVisible = () => {
    setSelectedIds((current) => {
      const next = new Set(current)
      if (allVisibleSelected) {
        selectableIds.forEach((feedbackId) => next.delete(feedbackId))
      } else {
        selectableIds.forEach((feedbackId) => next.add(feedbackId))
      }
      return next
    })
  }

  const openCompletion = () => {
    if (selectedIds.size === 0) return
    setResolutionNote('')
    setCompleteError('')
    setCompletionOpen(true)
  }

  const completeSelected = async () => {
    if (resolutionNote.trim().length < 5) {
      setCompleteError('请至少填写 5 个字符的改进说明')
      return
    }

    setCompleting(true)
    setCompleteError('')
    try {
      const response = await chatApi.completeAdminFeedback(
        Array.from(selectedIds),
        resolutionNote.trim()
      )
      if (response.data.code !== 200) {
        throw new Error(response.data.message || '更新反馈状态失败')
      }
      const count = response.data.data?.completedCount || selectedIds.size
      notify?.(`已将 ${count} 条反馈标记为完成`, 'success')
      onCompleted?.(count)
      setCompletionOpen(false)
      setSelectedIds(new Set())
      setRefreshKey((value) => value + 1)
    } catch (requestError) {
      setCompleteError(formatApiError(requestError, '更新反馈状态失败'))
    } finally {
      setCompleting(false)
    }
  }

  if (!open) return null

  const summary = adminPage.summary || EMPTY_SUMMARY

  return (
    <>
      <Dialog
        onClose={onClose}
        title={isAdmin ? '反馈管理' : '帮助与反馈'}
        eyebrow={isAdmin ? 'ADMIN / FEEDBACK QUEUE' : 'SUPPORT / FEEDBACK'}
        description={
          isAdmin
            ? '查看所有用户提交的反馈，完成处理后填写改进说明并归档。'
            : '先看看常见问题，也可以把问题、建议或使用体验直接提交给产品团队。'
        }
        size={isAdmin ? 'xl' : 'lg'}
        className={isAdmin ? 'feedback-dialog admin-feedback-dialog' : 'feedback-dialog'}
      >
        {isAdmin ? (
          <div className="admin-feedback-layout">
            <section className="admin-feedback-summary" aria-label="反馈统计">
              <div>
                <span>未完成</span>
                <strong>{summary.unfinished}</strong>
                <small>等待管理员处理</small>
              </div>
              <div>
                <span>已完成</span>
                <strong>{summary.completed}</strong>
                <small>已填写改进说明</small>
              </div>
              <div>
                <span>今日新增</span>
                <strong>{summary.today}</strong>
                <small>按提交时间统计</small>
              </div>
              <div>
                <span>全部反馈</span>
                <strong>{summary.total}</strong>
                <small>所有普通用户反馈</small>
              </div>
            </section>

            <section className="admin-feedback-toolbar" aria-label="反馈筛选">
              <div className="feedback-filter-tabs" role="tablist" aria-label="完成状态">
                <button
                  type="button"
                  role="tab"
                  aria-selected={statusFilter === 'UNFINISHED'}
                  className={statusFilter === 'UNFINISHED' ? 'active' : ''}
                  onClick={() => changeFilter('UNFINISHED')}
                >
                  未完成
                  <span>{summary.unfinished}</span>
                </button>
                <button
                  type="button"
                  role="tab"
                  aria-selected={statusFilter === 'COMPLETED'}
                  className={statusFilter === 'COMPLETED' ? 'active' : ''}
                  onClick={() => changeFilter('COMPLETED')}
                >
                  已完成
                  <span>{summary.completed}</span>
                </button>
                <button
                  type="button"
                  role="tab"
                  aria-selected={statusFilter === 'ALL'}
                  className={statusFilter === 'ALL' ? 'active' : ''}
                  onClick={() => changeFilter('ALL')}
                >
                  全部
                  <span>{summary.total}</span>
                </button>
              </div>

              <form className="feedback-search-form" onSubmit={applySearch}>
                <select
                  className="input feedback-select"
                  value={categoryFilter}
                  onChange={(event) => {
                    setCategoryFilter(event.target.value)
                    setPage(0)
                  }}
                  aria-label="按反馈类型筛选"
                >
                  <option value="">全部类型</option>
                  {CATEGORIES.map((item) => (
                    <option key={item.id} value={item.id}>{item.label}</option>
                  ))}
                </select>
                <input
                  className="input"
                  value={searchInput}
                  onChange={(event) => setSearchInput(event.target.value)}
                  placeholder="搜索反馈内容"
                  aria-label="搜索反馈内容"
                />
                <button type="submit" className="btn btn-ghost btn-sm">
                  搜索
                </button>
              </form>
            </section>

            {adminError && (
              <div className="form-error" role="alert">
                <IconAlert size={15} />
                <span>{adminError}</span>
              </div>
            )}

            {selectedIds.size > 0 && (
              <div className="feedback-bulk-bar" role="status">
                <span>
                  <IconListChecks size={18} />
                  已选择 {selectedIds.size} 条未完成反馈
                </span>
                <div>
                  <button
                    type="button"
                    className="btn btn-ghost btn-sm"
                    onClick={() => setSelectedIds(new Set())}
                  >
                    清空
                  </button>
                  <button
                    type="button"
                    className="btn btn-primary btn-sm"
                    onClick={openCompletion}
                  >
                    <IconCheck size={15} />
                    完成所选
                  </button>
                </div>
              </div>
            )}

            <section className="admin-feedback-list" aria-live="polite">
              <div className="feedback-list-head">
                <label>
                  <input
                    type="checkbox"
                    checked={allVisibleSelected}
                    onChange={toggleAllVisible}
                    disabled={selectableIds.length === 0}
                  />
                  <span>全选当前未完成</span>
                </label>
                <span>
                  共 {adminPage.totalElements || 0} 条
                  {adminLoading ? ' · 正在刷新…' : ''}
                </span>
              </div>

              {adminLoading && adminPage.items.length === 0 ? (
                <div className="dialog-loading" role="status">
                  <span className="send-progress" aria-hidden="true" />
                  正在读取反馈…
                </div>
              ) : adminPage.items.length === 0 ? (
                <div className="dialog-empty">
                  <IconShield size={26} />
                  <strong>当前筛选下没有反馈</strong>
                  <span>可以切换完成状态或清空搜索条件。</span>
                </div>
              ) : (
                adminPage.items.map((feedback) => {
                  const isCompleted = feedback.status === 'COMPLETED'
                  return (
                    <article
                      key={feedback.id}
                      className={`admin-feedback-card ${isCompleted ? 'is-completed' : ''}`}
                    >
                      <div className="feedback-select-column">
                        {!isCompleted ? (
                          <input
                            type="checkbox"
                            checked={selectedIds.has(feedback.id)}
                            onChange={() => toggleFeedbackSelection(feedback.id)}
                            aria-label={`选择反馈：${feedback.content}`}
                          />
                        ) : (
                          <span className="feedback-complete-mark" aria-label="已完成">
                            <IconCheck size={15} />
                          </span>
                        )}
                      </div>

                      <div className="feedback-card-main">
                        <div className="feedback-card-head">
                          <div>
                            <strong>
                              {feedback.nickname || feedback.username || `用户 #${feedback.userId}`}
                            </strong>
                            <span>
                              {feedback.username ? `@${feedback.username}` : `UID ${feedback.userId}`}
                            </span>
                          </div>
                          <div className="feedback-card-badges">
                            <span className="feedback-category-badge">
                              {CATEGORY_LABELS[feedback.category] || feedback.category}
                            </span>
                            <span className={`feedback-status-badge ${isCompleted ? 'completed' : 'open'}`}>
                              {isCompleted ? '已完成' : '未完成'}
                            </span>
                          </div>
                        </div>

                        <p className="feedback-card-content">{feedback.content}</p>

                        <dl className="feedback-card-meta">
                          <div>
                            <dt>提交时间</dt>
                            <dd>{formatDateTime(feedback.createTime)}</dd>
                          </div>
                          <div>
                            <dt>联系方式</dt>
                            <dd>{feedback.contact || '未提供'}</dd>
                          </div>
                          <div>
                            <dt>反馈编号</dt>
                            <dd>#{feedback.id}</dd>
                          </div>
                        </dl>

                        {isCompleted && (
                          <div className="feedback-resolution">
                            <div>
                              <strong>完成说明</strong>
                              <span>
                                {feedback.resolvedByName || `管理员 #${feedback.resolvedBy}`}
                                {feedback.resolvedAt
                                  ? ` · ${formatDateTime(feedback.resolvedAt)}`
                                  : ''}
                              </span>
                            </div>
                            <p>{feedback.resolutionNote || '未填写说明'}</p>
                          </div>
                        )}
                      </div>
                    </article>
                  )
                })
              )}

              {adminPage.totalPages > 1 && (
                <div className="feedback-pagination">
                  <button
                    type="button"
                    className="btn btn-ghost btn-sm"
                    disabled={page <= 0 || adminLoading}
                    onClick={() => setPage((current) => Math.max(0, current - 1))}
                  >
                    上一页
                  </button>
                  <span>
                    第 {page + 1} / {adminPage.totalPages} 页
                  </span>
                  <button
                    type="button"
                    className="btn btn-ghost btn-sm"
                    disabled={page + 1 >= adminPage.totalPages || adminLoading}
                    onClick={() => setPage((current) => current + 1)}
                  >
                    下一页
                  </button>
                </div>
              )}
            </section>
          </div>
        ) : (
          <div className="feedback-layout">
            <FeedbackSubmitPanel
              category={category}
              setCategory={setCategory}
              content={content}
              setContent={setContent}
              contact={contact}
              setContact={setContact}
              submitting={submitting}
              error={error}
              submitted={submitted}
              submit={submit}
              resetForm={resetForm}
            />
          </div>
        )}
      </Dialog>

      {completionOpen && (
        <Dialog
          onClose={() => {
            if (!completing) setCompletionOpen(false)
          }}
          title="完成反馈"
          eyebrow={`${selectedIds.size} ITEMS / RESOLUTION`}
          description="提交后，所选反馈会标记为已完成，并记录当前管理员和完成时间。"
          size="sm"
          dismissible={!completing}
        >
          <div className="feedback-completion-form">
            {completeError && (
              <div className="form-error" role="alert">
                <IconAlert size={15} />
                <span>{completeError}</span>
              </div>
            )}
            <label className="field">
              <span>改进说明</span>
              <textarea
                className="input feedback-textarea"
                value={resolutionNote}
                onChange={(event) => setResolutionNote(event.target.value)}
                placeholder="说明已修复的问题、实现的改进或处理结论…"
                maxLength={2000}
                required
                data-autofocus
              />
              <small>{resolutionNote.length} / 2000</small>
            </label>
            <div className="settings-form-actions">
              <button
                type="button"
                className="btn btn-ghost"
                onClick={() => setCompletionOpen(false)}
                disabled={completing}
              >
                取消
              </button>
              <button
                type="button"
                className="btn btn-primary"
                onClick={completeSelected}
                disabled={completing}
              >
                <IconCheck size={15} />
                {completing ? '正在提交…' : '确认完成'}
              </button>
            </div>
          </div>
        </Dialog>
      )}
    </>
  )
}
