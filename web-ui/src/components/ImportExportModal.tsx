import { useState, useRef } from 'react'
import { Upload } from 'lucide-react'
import Modal from './Modal'
import { apiPost } from '../utils/api'

interface ImportExportModalProps {
  isOpen: boolean
  onClose: () => void
  onImported: () => void
}

function ImportExportModal({ isOpen, onClose, onImported }: ImportExportModalProps) {
  const [scriptName, setScriptName] = useState<string>('')
  const [description, setDescription] = useState<string>('')
  const [fileContent, setFileContent] = useState<string>('')
  const [fileName, setFileName] = useState<string>('')
  const [status, setStatus] = useState<'idle' | 'saving' | 'success' | 'error'>('idle')
  const [errorMsg, setErrorMsg] = useState<string>('')
  const fileInputRef = useRef<HTMLInputElement>(null)
  // Set when the name is taken: the modal says which script exists and offers an explicit Replace (never silently)
  const [clash, setClash] = useState<string>('')

  if (!isOpen) return null

  const handleFileChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0]
    if (!file) return

    const baseName = file.name.replace(/\.py$/i, '')
    setFileName(file.name)
    if (!scriptName) {
      setScriptName(baseName)
    }

    const reader = new FileReader()
    reader.onload = (ev) => {
      setFileContent(ev.target?.result as string || '')
    }
    reader.onerror = () => {
      setErrorMsg('Failed to read file.')
      setStatus('error')
    }
    reader.readAsText(file)
  }

  const handleImport = async (replace = false) => {
    if (!scriptName.trim()) {
      setErrorMsg('Script name is required.')
      setStatus('error')
      return
    }
    if (!fileContent) {
      setErrorMsg('Please select a .py file.')
      setStatus('error')
      return
    }

    setStatus('saving')
    setErrorMsg('')
    setClash('')

    try {
      const res = await apiPost<{ success?: boolean; error?: string }>('/api/v1/scripts/save', {
        name: scriptName.trim(),
        code: fileContent,
        description: description.trim(),
        // an import is a new script unless the user confirmed replacing the one that is there
        ...(replace ? {} : { createOnly: true }),
      })
      if (res && res.success === false) throw new Error(res.error || 'the gateway refused the script')

      setStatus('success')
      onImported()

      // Auto-close after 1.5 seconds on success
      setTimeout(() => {
        handleClose()
      }, 1500)
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err)
      if (!replace && msg.includes('already exists')) {
        setClash(msg)
        setStatus('error')
        setErrorMsg('')
        return
      }
      setErrorMsg(`Import failed: ${msg}`)
      setStatus('error')
    }
  }

  const handleClose = () => {
    setScriptName('')
    setDescription('')
    setFileContent('')
    setFileName('')
    setStatus('idle')
    setErrorMsg('')
    setClash('')
    if (fileInputRef.current) fileInputRef.current.value = ''
    onClose()
  }

  return (
    <Modal
      isOpen={isOpen}
      onClose={handleClose}
      title={
        <>
          <Upload size={16} />
          Import Python Script
        </>
      }
      footer={
        <>
          <button className="modal-btn" onClick={handleClose}>
            Cancel
          </button>
          <button
            className="modal-btn primary"
            onClick={() => handleImport(false)}
            disabled={status === 'saving' || !fileContent}
          >
            {status === 'saving' ? 'Importing...' : 'Import'}
          </button>
        </>
      }
    >
      {/* File picker */}
      <div className="modal-field">
        <label className="modal-label" htmlFor="import-file-input">Select .py file</label>
        <div className="modal-file-row">
          <input
            ref={fileInputRef}
            type="file"
            accept=".py"
            onChange={handleFileChange}
            className="modal-file-input"
            id="import-file-input"
          />
          <label htmlFor="import-file-input" className="modal-file-btn">
            <Upload size={13} />
            Choose file
          </label>
          {fileName && (
            <span className="modal-file-name">{fileName}</span>
          )}
        </div>
      </div>

      {/* Script name */}
      <div className="modal-field">
        <label className="modal-label" htmlFor="import-script-name">Script name *</label>
        <input
          id="import-script-name"
          type="text"
          className="modal-input"
          value={scriptName}
          onChange={e => setScriptName(e.target.value)}
          placeholder="e.g. my_script"
        />
      </div>

      {/* Description */}
      <div className="modal-field">
        <label className="modal-label" htmlFor="import-description">Description (optional)</label>
        <input
          id="import-description"
          type="text"
          className="modal-input"
          value={description}
          onChange={e => setDescription(e.target.value)}
          placeholder="Brief description..."
        />
      </div>

      {/* Status messages */}
      {clash && (
        <div className="modal-status error" role="alert">
          {clash}
          <div style={{ marginTop: 8 }}>
            <button className="modal-btn" onClick={() => handleImport(true)}>Replace the existing script</button>
            {' '}or change the name above and press Import.
          </div>
        </div>
      )}
      {status === 'error' && errorMsg && (
        <div className="modal-status error" role="alert">{errorMsg}</div>
      )}
      {status === 'success' && (
        <div className="modal-status success" role="status">Script imported successfully!</div>
      )}
    </Modal>
  )
}

export default ImportExportModal
