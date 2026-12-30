import { useMutation } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { apiFetch } from '../api/client'
import { ApiError } from '../api/ApiError'
import { Button } from '../ui/Button'
import { FormMessage } from '../ui/FormMessage'

/** Listen to one finished clip without leaving the page. Give it `key={clipId}`, so a new clip starts fresh. */
export function ClipPlayer({ clipId }: { clipId: string }) {
  const { t } = useTranslation()
  const [url, setUrl] = useState<string | null>(null)
  // A blob address keeps the whole file in memory until it is released.
  useEffect(() => () => void (url && URL.revokeObjectURL(url)), [url])
  const load = useMutation({
    mutationFn: () => apiFetch<Blob>(`/clips/${clipId}/download`, { parse: 'blob' }),
    onSuccess: (audio) => setUrl(URL.createObjectURL(audio)),
  })

  if (url) {
    return (
      <audio
        controls
        autoPlay
        src={url}
        aria-label={t('clip.play')}
        style={{ width: '100%', colorScheme: 'dark' }}
      />
    )
  }
  return (
    <>
      <Button variant="ghost" disabled={load.isPending} onClick={() => load.mutate()}>
        {load.isPending ? t('auth.working') : t('clip.play')}
      </Button>
      {load.error ? (
        <FormMessage kind="error">
          {load.error instanceof ApiError ? load.error.message : t('error.generic')}
        </FormMessage>
      ) : null}
    </>
  )
}
