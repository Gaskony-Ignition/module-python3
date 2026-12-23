import { pathOf, nameOf, scriptUrl } from '../utils/scriptPaths'
import { useState, useEffect } from 'react'
import { Edit2, Save, Download, Copy } from 'lucide-react'
import { apiGet, apiPost } from '../utils/api'

interface ScriptDetailPanelProps {
  gatewayUrl: string
  scriptName: string | null
  onScriptSaved: () => void
  onScriptRenamed?: (oldName: string, newName: string) => void
}

interface ScriptData {
  name: string
  code: string
  description: string
  folderPath?: string
  updatedAt?: string
  hash?: string   // the gateway's version stamp as loaded; a save sends it so someone else's change is not replaced
}

function ScriptDetailPanel({
  gatewayUrl,
  scriptName,
  onScriptSaved,
  onScriptRenamed,
}: ScriptDetailPanelProps) {
  const [script, setScript] = useState<ScriptData | null>(null)
  const [isEditing, setIsEditing] = useState<boolean>(false)
  const [editName, setEditName] = useState<string>('')
  const [editCode, setEditCode] = useState<string>('')
  const [editDescription, setEditDescription] = useState<string>('')
  const [loading, setLoading] = useState<boolean>(false)
  const [saving, setSaving] = useState<boolean>(false)
  const [error, setError] = useState<string>('')
  // a save that was refused or cancelled: shown above the editor, which keeps the person's edit
  const [saveError, setSaveError] = useState<string>('')
  const [copyMsg, setCopyMsg] = useState<string>('')

  useEffect(() => {
    if (!scriptName) {
      setScript(null)
      setIsEditing(false)
      return
    }

    setLoading(true)
    setError('')
    setIsEditing(false)

    apiGet<Record<string, unknown>>(scriptUrl('load', scriptName))
      .then(raw => {
        // Handle both flat and nested response formats
        const data = (raw.script || raw) as Record<string, unknown>
        const loaded: ScriptData = {
          name: (data.name as string) || nameOf(scriptName),
          code: (data.code as string) || '',
          description: (data.description as string) || '',
          folderPath: (data.folderPath as string) || undefined,
          updatedAt: (data.updatedAt as string) || (data.lastModified as string) || '',
          hash: (data.hash as string) || undefined,
        }
        setScript(loaded)
        setEditCode(loaded.code)
        setEditDescription(loaded.description)
        setEditName(loaded.name)
      })
      .catch(err => {
        console.error('Failed to load script:', err)
        setError(`Failed to load script: ${err}`)
      })
      .finally(() => setLoading(false))
  }, [gatewayUrl, scriptName])

  const handleEdit = () => {
    if (!script) return
    setEditCode(script.code)
    setEditDescription(script.description)
    setEditName(script.name)
    setIsEditing(true)
  }

  const handleSave = async () => {
    if (!script) return
    setSaving(true)
    setError('')
    setSaveError('')

    const nameChanged = editName.trim() && editName.trim() !== script.name
    const newName = editName.trim() || script.name

    try {
      const send = (expectedHash: string | undefined) => apiPost<Record<string, unknown>>('/api/v1/scripts/save', {
        name: newName,
        code: editCode,
        description: editDescription,
        folderPath: script.folderPath || undefined,
        // a rename names the script it moves; nothing else is touched
        ...(nameChanged ? { previousPath: scriptName } : {}),
        // an edit in place says which version it started from: the gateway refuses (409) if it changed since
        ...(!nameChanged && expectedHash ? { expectedHash } : {}),
      })
      let saveResult: Record<string, unknown>
      try {
        saveResult = await send(script.hash)
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err)
        if (!msg.includes('changed by someone else')) throw err
        if (!window.confirm(`${msg}\n\nOK overwrites their change with yours. Cancel keeps their version.`)) {
          setSaveError(`Not saved: ${msg}`)   // their version stays; the edit stays open
          return
        }
        saveResult = await send('*')   // overwrite, but only if it is still there
      }

      // Verify the save succeeded
      if (saveResult.success === false) {
        throw new Error(String(saveResult.error || saveResult.message || 'Save failed'))
      }

      setScript(prev =>
        prev
          ? {
              ...prev,
              name: newName,
              code: editCode,
              description: editDescription,
              hash: ((saveResult.script as Record<string, unknown> | undefined)?.hash as string) || undefined,
            }
          : null
      )
      setIsEditing(false)

      if (nameChanged && onScriptRenamed) {
        onScriptRenamed(scriptName as string, pathOf({ name: newName, folderPath: script.folderPath }))
      } else {
        onScriptSaved()
      }
    } catch (err) {
      // the edit stays open so nothing typed is lost; the reason is shown above it
      const msg = err instanceof Error ? err.message : String(err)
      setSaveError(`Failed to save: ${msg}`)
      // gone (deleted, renamed or moved): the list refresh below drops it from view, so say so where it cannot be missed
      if (msg.includes('no longer there')) window.alert(msg)
      onScriptSaved() // Refresh list to restore correct state
    } finally {
      setSaving(false)
    }
  }

  const handleCancelEdit = () => {
    setSaveError('')
    setIsEditing(false)
    if (script) {
      setEditCode(script.code)
      setEditDescription(script.description)
      setEditName(script.name)
    }
  }

  const handleExport = () => {
    if (!script) return
    const blob = new Blob([script.code], { type: 'text/x-python' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `${script.name}.py`
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    URL.revokeObjectURL(url)
  }

  const handleCopy = () => {
    if (!script) return
    navigator.clipboard.writeText(script.code).then(() => {
      setCopyMsg('Copied!')
      setTimeout(() => setCopyMsg(''), 2000)
    }).catch(() => {
      setCopyMsg('Failed')
      setTimeout(() => setCopyMsg(''), 2000)
    })
  }

  if (!scriptName) {
    return (
      <div className="script-detail-empty">
        <p>Select a script from the list to view its details.</p>
      </div>
    )
  }

  if (loading) {
    return (
      <div className="script-detail-empty">
        <p>Loading {scriptName}...</p>
      </div>
    )
  }

  if (error) {
    return (
      <div className="script-detail-empty">
        <p className="script-detail-error">{error}</p>
      </div>
    )
  }

  if (!script) {
    return (
      <div className="script-detail-empty">
        <p>Script not found.</p>
      </div>
    )
  }

  return (
    <div className="script-detail-panel">
      {/* Header */}
      <div className="script-detail-header">
        <div className="script-detail-meta">
          {isEditing ? (
            <input
              type="text"
              className="script-detail-name-input"
              value={editName}
              onChange={e => setEditName(e.target.value)}
              placeholder="Script name"
              aria-label="Script name"
            />
          ) : (
            <h2 className="script-detail-name">{script.name}</h2>
          )}
          {script.updatedAt && !isEditing && (
            <span className="script-detail-updated">
              Last modified: {new Date(script.updatedAt).toLocaleString()}
            </span>
          )}
          {script.folderPath && !isEditing && (
            <span className="script-detail-folder">
              Folder: {script.folderPath}
            </span>
          )}
        </div>
        <div className="script-detail-actions">
          {!isEditing && (
            <>
              <button
                className="script-action-btn"
                onClick={handleCopy}
                title="Copy code"
              >
                <Copy size={14} />
                <span>{copyMsg || 'Copy'}</span>
              </button>
              <button
                className="script-action-btn"
                onClick={handleExport}
                title="Export as .py"
              >
                <Download size={14} />
                <span>Export</span>
              </button>
              <button
                className="script-action-btn primary"
                onClick={handleEdit}
                title="Edit script"
              >
                <Edit2 size={14} />
                <span>Edit</span>
              </button>
            </>
          )}
          {isEditing && (
            <>
              <button
                className="script-action-btn"
                onClick={handleCancelEdit}
                title="Cancel editing"
              >
                Cancel
              </button>
              <button
                className="script-action-btn primary"
                onClick={handleSave}
                disabled={saving}
                title="Save script"
              >
                <Save size={14} />
                <span>{saving ? 'Saving...' : 'Save'}</span>
              </button>
            </>
          )}
        </div>
      </div>

      {/* Description */}
      <div className="script-detail-description-row">
        <label className="script-detail-label">Description</label>
        {isEditing && saveError && <p className="script-detail-error" role="alert">{saveError}</p>}
        {isEditing ? (
          <input
            type="text"
            className="script-detail-desc-input"
            value={editDescription}
            onChange={e => setEditDescription(e.target.value)}
            placeholder="Optional description..."
          />
        ) : (
          <span className="script-detail-desc-text">
            {script.description || <em>No description</em>}
          </span>
        )}
      </div>

      {/* Code area */}
      <div className="script-detail-code-area">
        {isEditing ? (
          <textarea
            className="script-detail-editor"
            value={editCode}
            onChange={e => setEditCode(e.target.value)}
            spellCheck={false}
            autoComplete="off"
            autoCorrect="off"
            autoCapitalize="off"
          />
        ) : (
          <pre className="script-detail-code-block">
            <code>{script.code || '# (empty script)'}</code>
          </pre>
        )}
      </div>
    </div>
  )
}

export default ScriptDetailPanel
