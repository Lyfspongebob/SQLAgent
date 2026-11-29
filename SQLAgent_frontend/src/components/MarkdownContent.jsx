import React from 'react'
import ReactMarkdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
import CodeBlock from './CodeBlock'

const MARKDOWN_PLUGINS = [remarkGfm]

const MARKDOWN_COMPONENTS = {
  pre: CodeBlock,
  table: ({ children }) => (
    <div className="markdown-table-wrap">
      <table>{children}</table>
    </div>
  ),
}

export default function MarkdownContent({ children, className = '' }) {
  return (
    <div className={`transcript-copy ${className}`.trim()}>
      <ReactMarkdown
        remarkPlugins={MARKDOWN_PLUGINS}
        components={MARKDOWN_COMPONENTS}
      >
        {children || ''}
      </ReactMarkdown>
    </div>
  )
}
