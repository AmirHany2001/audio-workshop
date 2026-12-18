/**
 * The same cheap checks the server makes, done first so a wrong file fails at once instead of after a long
 * upload. The server still decides: its limits can change (the size is an app setting), and a renamed file
 * passes here but not there.
 */
export const ALLOWED_EXTENSIONS = ['mp3', 'wav', 'mp4', 'm4a']
export const SOFT_MAX_BYTES = 150 * 1024 * 1024

export type FileProblem = 'upload.unsupported' | 'upload.tooLarge' | 'upload.empty'

export function validateFile(file: File): FileProblem | null {
  const extension = file.name.split('.').pop()?.toLowerCase() ?? ''
  if (!file.name.includes('.') || !ALLOWED_EXTENSIONS.includes(extension)) return 'upload.unsupported'
  if (file.size === 0) return 'upload.empty'
  if (file.size > SOFT_MAX_BYTES) return 'upload.tooLarge'
  return null
}
