import { Trans } from 'react-i18next'

/** "I accept the terms of use and the privacy notice", with both linked. They open in a new tab so the form is not lost. */
export function TermsLabel() {
  return (
    <Trans
      i18nKey="register.terms"
      components={{
        terms: <a href="/terms" target="_blank" rel="noopener noreferrer" />,
        privacy: <a href="/privacy" target="_blank" rel="noopener noreferrer" />,
      }}
    />
  )
}
