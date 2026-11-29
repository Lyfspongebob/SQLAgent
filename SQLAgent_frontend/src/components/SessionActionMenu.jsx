import React, { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import {
  IconListChecks,
  IconPencil,
  IconPin,
  IconShare,
  IconTrash,
} from './Icons'

export default function SessionActionMenu({
  session,
  anchorRect,
  onClose,
  onRename,
  onTogglePin,
  onShare,
  onSelect,
  onDelete,
}) {
  const menuRef = useRef(null)
  const [position, setPosition] = useState({
    top: Math.max(12, anchorRect.bottom + 8),
    left: Math.max(12, anchorRect.right + 8),
  })

  useLayoutEffect(() => {
    const menu = menuRef.current
    if (!menu) return
    const bounds = menu.getBoundingClientRect()
    const gap = 8
    let left = anchorRect.right + gap
    if (left + bounds.width > window.innerWidth - 12) {
      left = anchorRect.left - bounds.width - gap
    }
    left = Math.max(12, Math.min(left, window.innerWidth - bounds.width - 12))
    let top = anchorRect.bottom + 6
    if (top + bounds.height > window.innerHeight - 12) {
      top = anchorRect.top - bounds.height - 6
    }
    top = Math.max(12, Math.min(top, window.innerHeight - bounds.height - 12))
    setPosition({ top, left })
    menu.querySelector('button')?.focus()
  }, [anchorRect])

  useEffect(() => {
    const handlePointerDown = (event) => {
      if (menuRef.current?.contains(event.target)) return
      onClose()
    }
    const handleKeyDown = (event) => {
      if (event.key === 'Escape') {
        event.preventDefault()
        onClose()
        return
      }
      if (!['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) {
        return
      }
      const items = Array.from(
        menuRef.current?.querySelectorAll('[role="menuitem"]') || []
      )
      if (items.length === 0) return
      event.preventDefault()
      const currentIndex = items.indexOf(document.activeElement)
      let nextIndex = currentIndex
      if (event.key === 'ArrowDown') nextIndex = (currentIndex + 1) % items.length
      if (event.key === 'ArrowUp') {
        nextIndex = (currentIndex - 1 + items.length) % items.length
      }
      if (event.key === 'Home') nextIndex = 0
      if (event.key === 'End') nextIndex = items.length - 1
      items[nextIndex]?.focus()
    }
    document.addEventListener('pointerdown', handlePointerDown)
    document.addEventListener('keydown', handleKeyDown)
    window.addEventListener('resize', onClose)
    window.addEventListener('scroll', onClose, true)
    return () => {
      document.removeEventListener('pointerdown', handlePointerDown)
      document.removeEventListener('keydown', handleKeyDown)
      window.removeEventListener('resize', onClose)
      window.removeEventListener('scroll', onClose, true)
    }
  }, [onClose])

  const run = (callback) => {
    onClose()
    callback?.(session)
  }

  return createPortal(
    <div
      ref={menuRef}
      className="session-action-menu"
      role="menu"
      aria-label={`会话操作：${session.title || '新对话'}`}
      style={position}
    >
      <div className="session-action-title" title={session.title || '新对话'}>
        {session.title || '新对话'}
      </div>
      <div className="session-action-group">
        <button
          type="button"
          role="menuitem"
          onClick={() => run(onRename)}
        >
          <IconPencil size={17} />
          <span>重命名</span>
        </button>
        <button
          type="button"
          role="menuitem"
          onClick={() => run(onTogglePin)}
        >
          <IconPin size={17} />
          <span>{session.pinned ? '取消置顶' : '置顶'}</span>
        </button>
        <button
          type="button"
          role="menuitem"
          onClick={() => run(onShare)}
        >
          <IconShare size={17} />
          <span>分享</span>
        </button>
        <button
          type="button"
          role="menuitem"
          onClick={() => run(onSelect)}
        >
          <IconListChecks size={17} />
          <span>多选</span>
        </button>
      </div>
      <div className="session-action-group">
        <button
          type="button"
          role="menuitem"
          className="is-danger"
          onClick={() => run(onDelete)}
        >
          <IconTrash size={17} />
          <span>删除</span>
        </button>
      </div>
    </div>,
    document.body
  )
}
