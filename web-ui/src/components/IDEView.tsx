import { pathOf, nameOf, scriptUrl } from '../utils/scriptPaths'
import { useState, useRef, useCallback, useEffect } from 'react'
import CodeEditor from './CodeEditor'
import OutputPanel from './OutputPanel'
import ExecutionToolbar from './ExecutionToolbar'
import VersionSelector from './VersionSelector'
import Modal from './Modal'
import { apiGet, apiPost } from '../utils/api'
import './IDEView.css'

interface Props {
  gatewayUrl: string
  /** Lets the app show an unsaved marker on the sidebar item. */
  onDirtyChange?: (dirty: boolean) => void
}

interface ScriptEntry {
  name: string
  description?: string
  folderPath?: string
}

interface ScriptLoadData {
  name: string
  code: string
  description: string
  folderPath?: string
  pythonVersion?: string
  hash?: string
}

const DEFAULT_CODE = `# Create or load a script to get started\n`

const LAST_SCRIPT_KEY = 'python3-ide-last-script'

const DEFAULT_OUTPUT_SIZE = 220
const SPLIT_DIR_KEY = 'python3-ide-split-dir'

type SplitDirection = 'vertical' | 'horizontal'

function IDEView({ gatewayUrl, onDirtyChange }: Props) {
  const [code, setCode] = useState(DEFAULT_CODE)
  // What was last saved or loaded; the editor is "unsaved" whenever it differs.
  const [savedCode, setSavedCode] = useState(DEFAULT_CODE)
  // The loaded script's folder and description, so a save writes back to the same file
  // instead of a second copy at the root with the description blanked.
  const [loadedMeta, setLoadedMeta] = useState<{ folderPath: string; description: string }>({ folderPath: '', description: '' })
  const [saveAsOpen, setSaveAsOpen] = useState(false)
  // the gateway's version stamp of the script as loaded: a Save sends it, so a change made meanwhile is refused, not replaced
  const [loadedHash, setLoadedHash] = useState<string | null>(null)
  // a refused Save As (the name is taken) stays in the dialog, where the user is looking, not in a tab they have to open
  const [saveAsError, setSaveAsError] = useState('')
  const [saveAsName, setSaveAsName] = useState('')
  const [saveAsFolder, setSaveAsFolder] = useState('')
  const [saveAsDescription, setSaveAsDescription] = useState('')
  const dirty = code !== savedCode
  const [output, setOutput] = useState('')
  const [error, setError] = useState('')
  const [executionTime, setExecutionTime] = useState<number | null>(null)
  const [isExecuting, setIsExecuting] = useState(false)
  const [selectedVersion, setSelectedVersion] = useState('')

  // Script loading state
  const [scriptList, setScriptList] = useState<ScriptEntry[]>([])
  const [showScriptMenu, setShowScriptMenu] = useState(false)
  const [loadedScriptName, setLoadedScriptName] = useState<string | null>(null)
  const scriptMenuRef = useRef<HTMLDivElement>(null)

  // Split direction state
  const [splitDirection, setSplitDirection] = useState<SplitDirection>(() => {
    return (localStorage.getItem(SPLIT_DIR_KEY) as SplitDirection) || 'vertical'
  })

  // Resize state (works for both vertical height and horizontal width)
  const [outputSize, setOutputSize] = useState(DEFAULT_OUTPUT_SIZE)
  const isDragging = useRef(false)
  const dragStart = useRef(0)
  const dragStartSize = useRef(DEFAULT_OUTPUT_SIZE)
  const containerRef = useRef<HTMLDivElement>(null)

  // Auto-load last script from localStorage on mount
  useEffect(() => {
    const lastScript = localStorage.getItem(LAST_SCRIPT_KEY)
    if (lastScript) {
      apiGet<Record<string, unknown>>(scriptUrl('load', lastScript))
        .then(raw => {
          const data = (raw.script || raw) as ScriptLoadData
          if (data.code) {
            setCode(data.code)
            setSavedCode(data.code)
            setLoadedMeta({ folderPath: data.folderPath || '', description: data.description || '' })
            setLoadedScriptName(nameOf(lastScript))
            setLoadedHash(data.hash ?? null)
          }
        })
        .catch(() => {
          localStorage.removeItem(LAST_SCRIPT_KEY)
        })
    }
  }, [])  // eslint-disable-line react-hooks/exhaustive-deps

  // Fetch script list when menu opens
  const fetchScripts = useCallback(async () => {
    try {
      const raw = await apiGet<ScriptEntry[] | { scripts?: ScriptEntry[] }>('/api/v1/scripts/list')
      const list: ScriptEntry[] = Array.isArray(raw)
        ? raw
        : (raw as { scripts?: ScriptEntry[] }).scripts || []
      setScriptList(list)
    } catch {
      setScriptList([])
    }
  }, [])

  const handleOpenScriptMenu = useCallback(() => {
    fetchScripts()
    setShowScriptMenu(prev => !prev)
  }, [fetchScripts])

  // Close menu on outside click
  useEffect(() => {
    if (!showScriptMenu) return
    const handler = (e: MouseEvent) => {
      if (scriptMenuRef.current && !scriptMenuRef.current.contains(e.target as Node)) {
        setShowScriptMenu(false)
      }
    }
    document.addEventListener('mousedown', handler)
    return () => document.removeEventListener('mousedown', handler)
  }, [showScriptMenu])

  const handleLoadScript = useCallback(async (name: string) => {
    setShowScriptMenu(false)
    try {
      const raw = await apiGet<Record<string, unknown>>(scriptUrl('load', name))
      const data = (raw.script || raw) as ScriptLoadData
      if (dirty && !window.confirm('Loading another script will discard your unsaved changes. Continue?')) return
      setCode(data.code || '')
      setSavedCode(data.code || '')
      setLoadedMeta({ folderPath: data.folderPath || '', description: data.description || '' })
      setSelectedVersion(data.pythonVersion || '')
      setLoadedScriptName(nameOf(name))
      setLoadedHash(data.hash ?? null)
      localStorage.setItem(LAST_SCRIPT_KEY, name)
      setOutput('')
      setError('')
      setExecutionTime(null)
    } catch (err) {
      setError(`Failed to load script: ${err instanceof Error ? err.message : err}`)
    }
  }, [dirty])

  // ---- Execute ----
  const handleExecute = useCallback(async () => {
    if (isExecuting) return
    setIsExecuting(true)
    setOutput('')
    setError('')
    setExecutionTime(null)

    try {
      const body: Record<string, unknown> = { code, variables: {} }
      if (selectedVersion) body.version = selectedVersion

      const data = await apiPost<{
        success: boolean
        result?: unknown
        output?: unknown
        error?: string
        traceback?: string
        executionTimeMs?: number
        executionTime?: number
      }>('/api/v1/exec', body, 60_000)

      if (data.success) {
        // output is what the script printed; the gateway omits it when it is the result itself.
        const printed = typeof data.output === 'string' ? data.output : ''
        const resultText = data.result !== undefined && data.result !== null ? String(data.result) : ''
        setOutput(printed + resultText)
        const timing = data.executionTimeMs ?? data.executionTime ?? null
        setExecutionTime(typeof timing === 'number' ? timing : null)
      } else {
        let errMsg = data.error ?? 'Execution failed'
        if (data.traceback) errMsg = errMsg + '\n\n' + data.traceback
        setError(errMsg)
        const timing = data.executionTimeMs ?? data.executionTime ?? null
        setExecutionTime(typeof timing === 'number' ? timing : null)
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Network error')
    } finally {
      setIsExecuting(false)
    }
  }, [code, isExecuting, selectedVersion])

  // ---- Save (writes back to the loaded script; with none loaded it opens Save As) ----
  const handleSave = useCallback(async () => {
    if (!loadedScriptName) {
      openSaveAs()
      return
    }

    const send = (expectedHash: string | null) => apiPost<{ success?: boolean; error?: string; message?: string; script?: { hash?: string } }>(
      '/api/v1/scripts/save',
      {
        name: loadedScriptName, code, description: loadedMeta.description, folderPath: loadedMeta.folderPath,
        pythonVersion: selectedVersion,
        // the gateway refuses (409) if the script changed or went away since it was loaded
        ...(expectedHash ? { expectedHash } : {}),
      },
      10_000,
    )
    try {
      let data
      try {
        data = await send(loadedHash)
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err)
        if (msg.includes('changed by someone else')) {
          // two people edited it: the later Save must not silently replace the earlier edit
          if (!window.confirm(`${msg}\n\nOK overwrites their change with yours. Cancel keeps their version (reload the script to see it).`)) return
          // '*': overwrite their change, but only if the script is still there (a delete meanwhile is not undone)
          try {
            data = await send('*')
          } catch (err2) {
            // deleted, renamed or moved while the choice was open: nothing is written, and the person is told
            const msg2 = err2 instanceof Error ? err2.message : String(err2)
            window.alert(msg2)
            setError(`Save failed: ${msg2}`)
            return
          }
        } else if (msg.includes('no longer there')) {
          window.alert(msg)
          setError(`Save failed: ${msg}`)
          return
        } else {
          throw err
        }
      }
      if (data.success !== false) {
        setSavedCode(code)
        setLoadedHash(data.script?.hash ?? null)
        setError('')
        setOutput(prev => (prev ? prev + '\n' : '') + `[Saved "${loadedScriptName}"]`)
      } else {
        setError(`Save failed: ${data.error ?? data.message ?? 'Unknown error'}`)
      }
    } catch (err) {
      setError(`Save failed: ${err instanceof Error ? err.message : 'Network error'}`)
    }
  }, [code, loadedScriptName, loadedMeta, selectedVersion, loadedHash]) // eslint-disable-line react-hooks/exhaustive-deps

  // ---- Save As: one dialog with name, folder and description ----
  function openSaveAs() {
    setSaveAsName(loadedScriptName || '')
    setSaveAsFolder(loadedMeta.folderPath)
    setSaveAsDescription(loadedMeta.description)
    setSaveAsError('')
    fetchScripts()
    setSaveAsOpen(true)
  }

  const handleSaveAsConfirm = useCallback(async () => {
    const name = saveAsName.trim()
    if (!name) return
    const folderPath = saveAsFolder.trim().replace(/^\/+|\/+$/g, '')
    try {
      const data = await apiPost<{ success?: boolean; error?: string; message?: string }>(
        '/api/v1/scripts/save',
        // createOnly: Save As makes a new script; one already at that folder and name is refused (409), never replaced
        { name, code, description: saveAsDescription, folderPath, pythonVersion: selectedVersion, createOnly: true },
        10_000,
      )
      if (data.success !== false) {
        setSaveAsOpen(false)
        setLoadedScriptName(name)
        setLoadedMeta({ folderPath, description: saveAsDescription })
        setLoadedHash((data as { script?: { hash?: string } }).script?.hash ?? null)
        setSavedCode(code)
        setError('')
        localStorage.setItem(LAST_SCRIPT_KEY, pathOf({ name, folderPath }))
        setOutput(prev => (prev ? prev + '\n' : '') + `[Saved as "${name}"${folderPath ? ` in ${folderPath}` : ''}]`)
      } else {
        setSaveAsError(data.error ?? data.message ?? 'Unknown error')
      }
    } catch (err) {
      setSaveAsError(err instanceof Error ? err.message : 'Network error')
    }
  }, [code, saveAsName, saveAsFolder, saveAsDescription, selectedVersion])

  // ---- Clear ----
  const handleClear = useCallback(() => {
    setOutput('')
    setError('')
    setExecutionTime(null)
  }, [])

  const handleClearAll = useCallback(() => {
    if (dirty && !window.confirm('Clear the editor? Your unsaved changes will be lost.')) return
    setCode(DEFAULT_CODE)
    setSavedCode(DEFAULT_CODE)
    setLoadedMeta({ folderPath: '', description: '' })
    setOutput('')
    setError('')
    setExecutionTime(null)
    setLoadedScriptName(null)
    localStorage.removeItem(LAST_SCRIPT_KEY)
  }, [dirty])

  useEffect(() => { onDirtyChange?.(dirty) }, [dirty, onDirtyChange])

  // Ctrl+S / Cmd+S saves (the toolbar tooltip has always promised it); the editor also binds it
  // so the browser's own "save page" never opens while the cursor is in the code.
  const saveRef = useRef(handleSave)
  useEffect(() => { saveRef.current = handleSave }, [handleSave])
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && !e.shiftKey && e.key.toLowerCase() === 's') {
        e.preventDefault()
        saveRef.current()
      }
    }
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [])

  // Closing the tab with unsaved code asks first.
  useEffect(() => {
    if (!dirty) return
    const onUnload = (e: BeforeUnloadEvent) => { e.preventDefault() }
    window.addEventListener('beforeunload', onUnload)
    return () => window.removeEventListener('beforeunload', onUnload)
  }, [dirty])

  // ---- Split toggle ----
  const handleToggleSplit = useCallback(() => {
    setSplitDirection(prev => {
      const next = prev === 'vertical' ? 'horizontal' : 'vertical'
      localStorage.setItem(SPLIT_DIR_KEY, next)
      setOutputSize(DEFAULT_OUTPUT_SIZE)
      return next
    })
  }, [])

  // ---- Resize handle drag (works for both vertical and horizontal) ----
  const handleResizeMouseDown = useCallback((e: React.MouseEvent) => {
    e.preventDefault()
    isDragging.current = true
    dragStart.current = splitDirection === 'vertical' ? e.clientY : e.clientX
    dragStartSize.current = outputSize
    document.body.style.cursor = splitDirection === 'vertical' ? 'row-resize' : 'col-resize'
    document.body.style.userSelect = 'none'
  }, [outputSize, splitDirection])

  useEffect(() => {
    const onMouseMove = (e: MouseEvent) => {
      if (!isDragging.current || !containerRef.current) return
      const rect = containerRef.current.getBoundingClientRect()
      if (splitDirection === 'vertical') {
        const delta = dragStart.current - e.clientY
        const newSize = Math.max(80, Math.min(rect.height - 150, dragStartSize.current + delta))
        setOutputSize(newSize)
      } else {
        const delta = dragStart.current - e.clientX
        const newSize = Math.max(200, Math.min(rect.width - 300, dragStartSize.current + delta))
        setOutputSize(newSize)
      }
    }

    const onMouseUp = () => {
      if (!isDragging.current) return
      isDragging.current = false
      document.body.style.cursor = ''
      document.body.style.userSelect = ''
    }

    document.addEventListener('mousemove', onMouseMove)
    document.addEventListener('mouseup', onMouseUp)
    return () => {
      document.removeEventListener('mousemove', onMouseMove)
      document.removeEventListener('mouseup', onMouseUp)
    }
  }, [splitDirection])

  // Group scripts by folder for the dropdown
  const rootScripts = scriptList.filter(s => !s.folderPath)
  const folderMap: Record<string, ScriptEntry[]> = {}
  for (const s of scriptList) {
    if (s.folderPath) {
      if (!folderMap[s.folderPath]) folderMap[s.folderPath] = []
      folderMap[s.folderPath].push(s)
    }
  }

  return (
    <div className="ide-view" ref={containerRef}>
      {/* Toolbar */}
      <ExecutionToolbar
        onExecute={handleExecute}
        onClear={handleClearAll}
        onSave={handleSave}
        onSaveAs={openSaveAs}
        isExecuting={isExecuting}
        splitDirection={splitDirection}
        onToggleSplit={handleToggleSplit}
      >
        <VersionSelector
          gatewayUrl={gatewayUrl}
          selectedVersion={selectedVersion}
          onVersionChange={setSelectedVersion}
        />
        <div className="ide-script-loader" ref={scriptMenuRef}>
          <button
            className="exec-toolbar-btn exec-toolbar-btn--secondary"
            onClick={handleOpenScriptMenu}
            title="Load a saved script"
          >
            Load Script
          </button>
          {showScriptMenu && (
            <div className="ide-script-menu">
              {scriptList.length === 0 ? (
                <div className="ide-script-menu-empty">No saved scripts</div>
              ) : (
                <>
                  {Object.keys(folderMap).sort().map(folder => (
                    <div key={folder}>
                      <div className="ide-script-menu-folder">{folder}</div>
                      {folderMap[folder].map(s => (
                        <button
                          key={s.name}
                          className="ide-script-menu-item ide-script-menu-item--indented"
                          onClick={() => handleLoadScript(pathOf(s))}
                          title={s.description || s.name}
                        >
                          {s.name}
                        </button>
                      ))}
                    </div>
                  ))}
                  {rootScripts.map(s => (
                    <button
                      key={s.name}
                      className="ide-script-menu-item"
                      onClick={() => handleLoadScript(pathOf(s))}
                      title={s.description || s.name}
                    >
                      {s.name}
                    </button>
                  ))}
                </>
              )}
            </div>
          )}
        </div>
      </ExecutionToolbar>

      {/* Loaded script indicator */}
      {(loadedScriptName || dirty) && (
        <div className="ide-loaded-script-bar">
          {loadedScriptName
            ? <>Editing: <strong>{loadedMeta.folderPath ? `${loadedMeta.folderPath}/` : ''}{loadedScriptName}</strong></>
            : <>Not saved yet</>}
          {dirty && <span className="ide-unsaved" data-testid="unsaved-marker" title="Unsaved changes"> ● unsaved changes</span>}
        </div>
      )}

      <Modal
        isOpen={saveAsOpen}
        onClose={() => setSaveAsOpen(false)}
        title="Save script"
        footer={(
          <>
            <button className="exec-toolbar-btn exec-toolbar-btn--ghost" onClick={() => setSaveAsOpen(false)}>Cancel</button>
            <button className="exec-toolbar-btn exec-toolbar-btn--run" onClick={handleSaveAsConfirm} disabled={!saveAsName.trim()}>Save</button>
          </>
        )}
      >
        <div className="ide-saveas-form">
          {saveAsError && <div role="alert" className="ide-saveas-error" style={{ color: 'var(--error, #f85149)' }}>{saveAsError}</div>}
          <label>Name
            <input aria-label="Script name" value={saveAsName} onChange={e => setSaveAsName(e.target.value)} autoFocus />
          </label>
          <label>Folder (leave empty for the top level)
            <input aria-label="Folder" list="ide-folders" value={saveAsFolder} onChange={e => setSaveAsFolder(e.target.value)} placeholder="e.g. Reports/Daily" />
            <datalist id="ide-folders">
              {Object.keys(folderMap).sort().map(f => <option key={f} value={f} />)}
            </datalist>
          </label>
          <label>Description (optional)
            <input aria-label="Description" value={saveAsDescription} onChange={e => setSaveAsDescription(e.target.value)} />
          </label>
        </div>
      </Modal>

      {/* Content area (switches between column and row layout) */}
      <div className={`ide-content-area ide-content-area--${splitDirection}`}>
        {/* Editor */}
        <div className="ide-editor-area">
          <CodeEditor
            value={code}
            onChange={setCode}
            onExecute={handleExecute}
            onSave={handleSave}
          />
        </div>

        {/* Resize handle */}
        <div
          className={`ide-resize-handle ide-resize-handle--${splitDirection}`}
          onMouseDown={handleResizeMouseDown}
          title="Drag to resize output panel"
          role="separator"
          aria-label="Resize output panel"
        />

        {/* Output panel */}
        <div
          className="ide-output-area"
          style={splitDirection === 'vertical'
            ? { height: outputSize }
            : { width: outputSize }
          }
        >
          <OutputPanel
            output={output}
            error={error}
            executionTime={executionTime}
            isExecuting={isExecuting}
            onClear={handleClear}
          />
        </div>
      </div>
    </div>
  )
}

export default IDEView
