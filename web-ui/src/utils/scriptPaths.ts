/**
 * A script is identified by its folder and its name. The page passes "Folder/Name" (or just the name at the top
 * level) wherever it used to pass a bare name, so two folders can hold scripts of the same name.
 */
export const pathOf = (s: { name: string; folderPath?: string }): string =>
  s.folderPath ? `${s.folderPath}/${s.name}` : s.name

export const nameOf = (path: string): string => path.slice(path.lastIndexOf('/') + 1)

export const folderOf = (path: string): string =>
  path.includes('/') ? path.slice(0, path.lastIndexOf('/')) : ''

/** URL for loading or deleting the script at `path`; the folder is always sent, so an empty one means the top level. */
export const scriptUrl = (action: 'load' | 'delete', path: string): string =>
  `/api/v1/scripts/${action}/${encodeURIComponent(nameOf(path))}?folder=${encodeURIComponent(folderOf(path))}`
