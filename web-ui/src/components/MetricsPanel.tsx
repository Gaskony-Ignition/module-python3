interface Metrics {
  totalExecutions: number
  successfulExecutions: number
  failedExecutions: number
  averageLatencyMs: number
  maxLatencyMs: number
  errorRate: number
}

interface MetricsPanelProps {
  metrics: Metrics | null
}

function latencyClass(ms: number): string {
  if (ms < 100) return 'diag-metric-value--good'
  if (ms < 500) return 'diag-metric-value--warn'
  return 'diag-metric-value--danger'
}

function MetricsPanel({ metrics }: MetricsPanelProps) {
  if (!metrics) {
    return (
      <div className="diag-panel">
        <h3 className="diag-panel__title">Execution Metrics</h3>
        <p className="diag-panel__empty">No metrics data available.</p>
      </div>
    )
  }

  const {
    totalExecutions,
    successfulExecutions,
    failedExecutions,
    averageLatencyMs,
    maxLatencyMs,
    errorRate,
  } = metrics

  const errorRateClass = errorRate > 5 ? 'diag-metric-value--danger' : 'diag-metric-value--good'
  const avgLatClass = latencyClass(averageLatencyMs)
  const maxLatClass = latencyClass(maxLatencyMs)

  // Six small cards, three to a row, so the panel is as short as the pool panel beside it.
  const cards: { label: string; value: string; cls: string }[] = [
    { label: 'Total Executions', value: totalExecutions.toLocaleString(), cls: '' },
    { label: 'Successful', value: successfulExecutions.toLocaleString(), cls: 'diag-metric-value--good' },
    { label: 'Failed', value: failedExecutions.toLocaleString(), cls: failedExecutions > 0 ? 'diag-metric-value--danger' : '' },
    { label: 'Avg Latency', value: `${averageLatencyMs.toFixed(1)} ms`, cls: avgLatClass },
    { label: 'Max Latency', value: `${maxLatencyMs.toFixed(1)} ms`, cls: maxLatClass },
    { label: 'Error Rate', value: `${errorRate.toFixed(2)}%`, cls: errorRateClass },
  ]

  return (
    <div className="diag-panel">
      <h3 className="diag-panel__title">Execution Metrics</h3>

      <div className="diag-metrics-grid">
        {cards.map((c) => (
          <div key={c.label} className="diag-stat" role="group" aria-label={c.label}>
            <span className="diag-stat__label">{c.label}</span>
            <span className={`diag-stat__value ${c.cls}`}>{c.value}</span>
          </div>
        ))}
      </div>
    </div>
  )
}

export default MetricsPanel
