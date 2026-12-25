import { useEffect, useState } from 'react'
import { apiGet } from '../utils/api'
import './PythonStatus.css'

interface Status {
  state: 'ready' | 'starting' | 'failed'
  pythonFound: boolean
  pythonVersion?: string
  pythonPath?: string
  source?: string
  reason?: string
  fix?: string[]
}

interface Props {
  /** "banner" shows only when something is wrong; "card" (the Dashboard) only which Python was found. */
  variant: 'banner' | 'card'
}

/**
 * Whether a Python was found, and when it was not, why and what to do. This used to be visible only
 * in the gateway log while the module list said "Running".
 */
function PythonStatus({ variant }: Props) {
  const [status, setStatus] = useState<Status | null>(null)

  useEffect(() => {
    let cancelled = false
    let timer: number | undefined
    const load = async () => {
      try {
        const s = await apiGet<Status>('/api/v1/status')
        if (cancelled) return
        setStatus(s)
        // Keep asking while it is starting, so the banner clears itself when the pool comes up.
        if (s.state !== 'ready') timer = window.setTimeout(load, 5000)
      } catch {
        if (!cancelled) timer = window.setTimeout(load, 10000)
      }
    }
    load()
    return () => { cancelled = true; if (timer) window.clearTimeout(timer) }
  }, [])

  if (!status) return null
  if (variant === 'banner' && status.state === 'ready') return null
  // While Python is starting or has failed, the app-wide banner above every view says so (with the fix list); the
  // Dashboard does not show it a second time, which would also push its Quick Actions off a 1366x640 screen.
  if (variant === 'card' && status.state !== 'ready') return null

  if (status.state === 'ready') {
    return (
      <div className="python-status python-status--ok" data-testid="python-status">
        <strong>Python {status.pythonVersion} found.</strong>{' '}
        <code>{status.pythonPath}</code>{status.source ? <> — {status.source}</> : null}
      </div>
    )
  }
  if (status.state === 'starting') {
    return (
      <div className="python-status python-status--wait" data-testid="python-status" role="status">
        Starting Python… {status.reason}
      </div>
    )
  }
  return (
    <div className="python-status python-status--bad" data-testid="python-status" role="alert">
      <strong>No Python is running.</strong> {status.reason}
      {status.fix && status.fix.length > 0 && (
        <ul>
          {status.fix.map((f, i) => <li key={i}>{f}</li>)}
        </ul>
      )}
    </div>
  )
}

export default PythonStatus
