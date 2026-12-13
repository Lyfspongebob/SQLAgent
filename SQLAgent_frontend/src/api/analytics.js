import { useEffect, useState } from 'react'
import api from './user'
import { formatApiError } from './errors'

export function useAnalytics(path, revision) {
  const [result, setResult] = useState(null)
  const key = `${revision}:${path}`
  useEffect(() => {
    const controller = new AbortController()
    api.get(`/admin/analytics/${path}`, { signal: controller.signal })
      .then(({ data }) => { if (!controller.signal.aborted) setResult({ key, path, data: data.data }) })
      .catch(err => { if (!controller.signal.aborted) setResult({ key, error: formatApiError(err, '读取统计失败') }) })
    return () => controller.abort()
  }, [path, key])
  // Keep the current page during a refresh, but never show rows from a different path or date range.
  return result?.key === key || (result?.path === path && result.data) ? result : {}
}
