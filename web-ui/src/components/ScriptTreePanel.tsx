import { pathOf, nameOf, folderOf, scriptUrl } from '../utils/scriptPaths'
import { useState } from 'react'
import {
  FileCode,
  RefreshCw,
  Search,
  Trash2,
  Folder,
  FolderOpen,
  ChevronRight,
  ChevronDown,
  Edit2,
  FolderInput,
} from 'lucide-react'
import { apiPost, apiGet } from '../utils/api'

interface ScriptEntry {
  name: string
  description?: string
  updatedAt?: string
  folderPath?: string
}

interface ScriptLoadData {
  pythonVersion?: string
  name: string
  code: string
  description: string
  folderPath?: string
  updatedAt?: string
}

interface ScriptTreePanelProps {
  scripts: ScriptEntry[]
  folders: string[]
  selectedScript: string | null
  onSelectScript: (name: string) => void
  onDeleteScript: (name: string) => void
  onRenameScript: (oldName: string, newName: string) => void
  onRefresh: () => void
  gatewayUrl: string
  onSelectFolder?: (folder: string | null) => void
  showToast: (message: string, type: 'success' | 'error') => void
}

function ScriptTreePanel({
  scripts,
  folders,
  selectedScript,
  onSelectScript,
  onDeleteScript,
  onRenameScript,
  onRefresh,
  onSelectFolder,
  showToast,
}: ScriptTreePanelProps) {
  const [filter, setFilter] = useState<string>('')
  // Track which folders are collapsed: key = folderPath, value = true if collapsed
  const [collapsed, setCollapsed] = useState<Record<string, boolean>>({})
  // Track inline rename state: key = script name, value = current input value or null if not renaming
  const [renaming, setRenaming] = useState<Record<string, string>>({})
  const [renameLoading, setRenameLoading] = useState<Record<string, boolean>>({})
  const [moveTarget, setMoveTarget] = useState<{name: string, currentFolder?: string} | null>(null)

  const filtered = scripts.filter(s =>
    s.name.toLowerCase().includes(filter.toLowerCase()) ||
    (s.description || '').toLowerCase().includes(filter.toLowerCase())
  )

  const toggleFolder = (folder: string) => {
    setCollapsed(prev => ({ ...prev, [folder]: !prev[folder] }))
  }

  const handleDelete = (e: React.SyntheticEvent, name: string) => {
    e.stopPropagation()
    if (window.confirm(`Delete script "${nameOf(name)}"?`)) {
      onDeleteScript(name)
    }
  }

  const startRename = (e: React.SyntheticEvent, name: string) => {
    e.stopPropagation()
    setRenaming(prev => ({ ...prev, [name]: name }))
  }

  const cancelRename = (name: string) => {
    setRenaming(prev => {
      const next = { ...prev }
      delete next[name]
      return next
    })
  }

  const commitRename = async (oldName: string) => {
    // Guard: if already loading (e.g. onBlur fires after Enter), skip
    if (renameLoading[oldName]) return
    const newName = (renaming[oldName] || '').trim()
    if (!newName || newName === nameOf(oldName)) {
      cancelRename(oldName)
      return
    }

    setRenameLoading(prev => ({ ...prev, [oldName]: true }))
    try {
      // Load existing script data
      const raw = await apiGet<Record<string, unknown>>(scriptUrl('load', oldName))
      // Handle both flat and nested response formats
      const scriptData = (raw.script || raw) as ScriptLoadData
      // Save under new name
      const saveResult = await apiPost<Record<string, unknown>>('/api/v1/scripts/save', {
        name: newName,
        code: scriptData.code || '',
        description: scriptData.description || '',
        folderPath: folderOf(oldName) || undefined,
        pythonVersion: scriptData.pythonVersion || undefined,
        // a rename names the script it moves; no other script is touched
        previousPath: oldName,
      })
      if (saveResult.success === false) {
        throw new Error(String(saveResult.error || saveResult.message || 'Save failed'))
      }
      cancelRename(oldName)
      onRenameScript(oldName, pathOf({ name: newName, folderPath: folderOf(oldName) }))
      showToast('Script renamed successfully', 'success')
    } catch (err) {
      showToast(`Failed to rename script: ${err}`, 'error')
      onRefresh() // Refresh list to restore correct state
    } finally {
      setRenameLoading(prev => {
        const next = { ...prev }
        delete next[oldName]
        return next
      })
    }
  }

  const handleRenameKeyDown = (e: React.KeyboardEvent, oldName: string) => {
    if (e.key === 'Enter') {
      e.preventDefault()
      commitRename(oldName)
    } else if (e.key === 'Escape') {
      cancelRename(oldName)
    }
  }

  const startMove = (e: React.SyntheticEvent, name: string, currentFolder?: string) => {
    e.stopPropagation()
    setMoveTarget({ name, currentFolder })
  }

  const executeMove = async (targetFolder: string | null) => {
    if (!moveTarget) return
    const { name } = moveTarget
    const trimmed = targetFolder || undefined

    try {
      const raw = await apiGet<Record<string, unknown>>(scriptUrl('load', name))
      const scriptData = (raw.script || raw) as ScriptLoadData
      await apiPost('/api/v1/scripts/save', {
        name: scriptData.name || nameOf(name),
        code: scriptData.code || '',
        description: scriptData.description || '',
        folderPath: trimmed,
        pythonVersion: scriptData.pythonVersion || undefined,
        previousPath: name,
      })
      onRefresh()
      showToast('Script moved successfully', 'success')
    } catch (err) {
      showToast(`Failed to move script: ${err}`, 'error')
    }
    setMoveTarget(null)
  }

  // Group scripts by folder
  // Folders come from props (union of script-derived + locally created)
  // Root scripts: folderPath is null/empty
  const rootScripts = filtered.filter(s => !s.folderPath)
  const scriptsByFolder: Record<string, ScriptEntry[]> = {}
  for (const folder of folders) {
    scriptsByFolder[folder] = filtered.filter(s => s.folderPath === folder)
  }

  const renderScriptItem = (script: ScriptEntry, indented: boolean) => {
    const key = pathOf(script)
    const isActive = selectedScript === key
    const isRenamingThis = key in renaming
    const isRenameLoading = !!renameLoading[key]

    return (
      <div
        key={key}
        className={`script-tree-item${isActive ? ' active' : ''}${indented ? ' indented' : ''}`}
        onClick={() => !isRenamingThis && onSelectScript(key)}
        onKeyDown={e => {
          if (!isRenamingThis && (e.key === 'Enter' || e.key === ' ')) { e.preventDefault(); onSelectScript(key) }
        }}
        title={isRenamingThis ? undefined : (script.description || script.name)}
        tabIndex={isRenamingThis ? undefined : 0}
        role={isRenamingThis ? undefined : 'button'}
      >
        <span className="script-tree-item-icon">
          <FileCode size={14} />
        </span>

        {isRenamingThis ? (
          <input
            className="script-tree-rename-input"
            value={renaming[key]}
            onChange={e =>
              setRenaming(prev => ({ ...prev, [key]: e.target.value }))
            }
            onKeyDown={e => handleRenameKeyDown(e, key)}
            onBlur={() => commitRename(key)}
            onClick={e => e.stopPropagation()}
            autoFocus
            disabled={isRenameLoading}
          />
        ) : (
          <span className="script-tree-item-name">{script.name}</span>
        )}

        {!isRenamingThis && (
          <span className="script-tree-item-actions">
            <span
              className="script-tree-action-btn"
              role="button"
              tabIndex={0}
              aria-label={`Rename ${script.name}`}
              title="Rename"
              onClick={e => startRename(e, key)}
              onKeyDown={e => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); startRename(e, key) } }}
            >
              <Edit2 size={11} />
            </span>
            <span
              className="script-tree-action-btn"
              role="button"
              tabIndex={0}
              aria-label={`Move ${script.name}`}
              title="Move to folder"
              onClick={e => startMove(e, key, script.folderPath)}
              onKeyDown={e => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); startMove(e, key, script.folderPath) } }}
            >
              <FolderInput size={11} />
            </span>
            <span
              className="script-tree-action-btn delete"
              role="button"
              tabIndex={0}
              aria-label={`Delete ${script.name}`}
              title={`Delete ${script.name}`}
              onClick={e => handleDelete(e, key)}
              onKeyDown={e => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); handleDelete(e, key) } }}
            >
              <Trash2 size={11} />
            </span>
          </span>
        )}
      </div>
    )
  }

  const isEmpty = filtered.length === 0 && folders.length === 0

  return (
    <div className="script-tree-panel">
      <div className="script-tree-toolbar">
        <div className="script-tree-search">
          <Search size={13} />
          <input
            type="text"
            placeholder="Filter scripts..."
            value={filter}
            onChange={e => setFilter(e.target.value)}
            className="script-tree-search-input"
          />
        </div>
        <button
          className="script-tree-refresh"
          onClick={onRefresh}
          title="Refresh scripts"
          aria-label="Refresh scripts"
        >
          <RefreshCw size={14} />
        </button>
      </div>

      <div className="script-tree-list">
        {isEmpty && (
          <div className="script-tree-empty">
            {filter ? 'No scripts match filter.' : 'No scripts saved yet.'}
          </div>
        )}

        {/* Folders with their scripts */}
        {folders.map(folder => {
          const folderScripts = scriptsByFolder[folder] || []
          const isCollapsed = !!collapsed[folder]
          return (
            <div key={folder} className="script-tree-folder">
              <div
                className="script-tree-folder-header"
                onClick={() => {
                  toggleFolder(folder)
                  if (onSelectFolder) onSelectFolder(folder)
                }}
                onKeyDown={e => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault()
                    toggleFolder(folder)
                    if (onSelectFolder) onSelectFolder(folder)
                  }
                }}
                title={folder}
                tabIndex={0}
                role="button"
                aria-expanded={!isCollapsed}
              >
                <span className="script-tree-folder-arrow">
                  {isCollapsed ? <ChevronRight size={13} /> : <ChevronDown size={13} />}
                </span>
                <span className="script-tree-folder-icon">
                  {isCollapsed ? <Folder size={14} /> : <FolderOpen size={14} />}
                </span>
                <span className="script-tree-folder-name">{folder}</span>
                <span className="script-tree-folder-count">{folderScripts.length}</span>
              </div>
              {!isCollapsed && (
                <div className="script-tree-folder-contents">
                  {folderScripts.length === 0 ? (
                    <div className="script-tree-folder-empty">Empty folder</div>
                  ) : (
                    folderScripts.map(s => renderScriptItem(s, true))
                  )}
                </div>
              )}
            </div>
          )
        })}

        {/* Root-level scripts (no folder) */}
        {rootScripts.map(s => renderScriptItem(s, false))}
      </div>

      {/* Move to folder modal */}
      {moveTarget && (
        <div className="script-move-overlay" onClick={() => setMoveTarget(null)}>
          <div className="script-move-modal" onClick={e => e.stopPropagation()}>
            <div className="script-move-title">Move "{nameOf(moveTarget.name)}" to:</div>
            <button
              className={`script-move-option${!moveTarget.currentFolder ? ' active' : ''}`}
              onClick={() => executeMove(null)}
            >
              Root (no folder)
            </button>
            {folders.map(f => (
              <button
                key={f}
                className={`script-move-option${moveTarget.currentFolder === f ? ' active' : ''}`}
                onClick={() => executeMove(f)}
              >
                {f}
              </button>
            ))}
          </div>
        </div>
      )}
    </div>
  )
}

export default ScriptTreePanel
