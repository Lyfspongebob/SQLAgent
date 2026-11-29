import React, { useEffect, useId, useRef } from 'react'
import { createPortal } from 'react-dom'

const dialogStack = []
let bodyLockCount = 0

function lockBodyScroll() {
  if (bodyLockCount === 0) {
    const scrollbarWidth = window.innerWidth - document.documentElement.clientWidth
    document.body.dataset.dialogScrollbar = String(scrollbarWidth)
    document.body.style.paddingRight = scrollbarWidth > 0 ? `${scrollbarWidth}px` : ''
    document.body.style.overflow = 'hidden'
  }
  bodyLockCount += 1
}

function unlockBodyScroll() {
  bodyLockCount = Math.max(0, bodyLockCount - 1)
  if (bodyLockCount > 0) return
  document.body.style.overflow = ''
  document.body.style.paddingRight = ''
  delete document.body.dataset.dialogScrollbar
}

function focusableElements(container) {
  return Array.from(container.querySelectorAll(
    'button:not([disabled]), [href], input:not([disabled]), ' +
    'select:not([disabled]), textarea:not([disabled]), ' +
    '[tabindex]:not([tabindex="-1"])'
  )).filter((element) => element.getClientRects().length > 0)
}

export default function Dialog({
  onClose,
  title,
  eyebrow,
  description,
  children,
  footer,
  className = '',
  size = 'md',
  dismissible = true,
  hideClose = false,
  ariaLabel,
}) {
  const titleId = useId()
  const descriptionId = useId()
  const panelRef = useRef(null)
  const onCloseRef = useRef(onClose)
  const dismissibleRef = useRef(dismissible)
  const stackId = useRef(`${titleId}-${Date.now()}-${Math.random()}`)

  useEffect(() => {
    onCloseRef.current = onClose
    dismissibleRef.current = dismissible
  }, [onClose, dismissible])

  useEffect(() => {
    const id = stackId.current
    const previouslyFocused = document.activeElement
    dialogStack.push(id)
    lockBodyScroll()

    const focusTimer = window.requestAnimationFrame(() => {
      const panel = panelRef.current
      if (!panel) return
      const preferred = panel.querySelector('[data-autofocus]')
      const focusables = focusableElements(panel)
      ;(preferred || focusables[0] || panel).focus()
    })

    const handleKeyDown = (event) => {
      if (dialogStack[dialogStack.length - 1] !== id) return
      if (event.key === 'Escape' && dismissibleRef.current) {
        event.preventDefault()
        onCloseRef.current?.()
        return
      }
      if (event.key !== 'Tab' || !panelRef.current) return

      const focusables = focusableElements(panelRef.current)
      if (focusables.length === 0) {
        event.preventDefault()
        panelRef.current.focus()
        return
      }
      const first = focusables[0]
      const last = focusables[focusables.length - 1]
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault()
        last.focus()
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault()
        first.focus()
      }
    }

    document.addEventListener('keydown', handleKeyDown)
    return () => {
      window.cancelAnimationFrame(focusTimer)
      document.removeEventListener('keydown', handleKeyDown)
      const stackIndex = dialogStack.lastIndexOf(id)
      if (stackIndex >= 0) dialogStack.splice(stackIndex, 1)
      unlockBodyScroll()
      if (
        previouslyFocused instanceof HTMLElement &&
        previouslyFocused.isConnected
      ) {
        previouslyFocused.focus()
      }
    }
  }, [])

  return createPortal(
    <div
      className="dialog-backdrop"
      onMouseDown={(event) => {
        if (
          dismissible &&
          event.target === event.currentTarget
        ) {
          onClose()
        }
      }}
    >
      <section
        ref={panelRef}
        className={`dialog-panel dialog-${size} ${className}`.trim()}
        role="dialog"
        aria-modal="true"
        aria-label={ariaLabel || (title ? undefined : '对话框')}
        aria-labelledby={title ? titleId : undefined}
        aria-describedby={description ? descriptionId : undefined}
        tabIndex={-1}
      >
        {(title || !hideClose) && (
          <header className="dialog-head">
            <div className="dialog-heading">
              {eyebrow && <p className="eyebrow">{eyebrow}</p>}
              {title && <h2 id={titleId}>{title}</h2>}
              {description && (
                <p id={descriptionId} className="dialog-description">
                  {description}
                </p>
              )}
            </div>
            {!hideClose && (
              <button
                type="button"
                className="dialog-close"
                onClick={onClose}
                aria-label="关闭对话框"
              >
                <svg
                  width="18"
                  height="18"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="1.7"
                  strokeLinecap="round"
                  aria-hidden="true"
                >
                  <path d="M6 6l12 12M18 6 6 18" />
                </svg>
              </button>
            )}
          </header>
        )}
        <div className="dialog-body">{children}</div>
        {footer && <footer className="dialog-footer">{footer}</footer>}
      </section>
    </div>,
    document.body
  )
}
