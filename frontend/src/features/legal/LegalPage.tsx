import { useTranslation } from 'react-i18next'
import { DOCUMENTS, type Language } from './content'
import styles from './LegalPage.module.css'

/** The privacy notice and the terms of use: plain public pages, no sign-in needed. */
export function LegalPage({ kind }: { kind: 'privacy' | 'terms' }) {
  const { i18n } = useTranslation()
  const language: Language = i18n.language.startsWith('ar') ? 'ar' : 'en'
  const doc = DOCUMENTS[language][kind]
  return (
    <main className={styles.page}>
      <h1>{doc.title}</h1>
      <p className={styles.updated}>{doc.updated}</p>
      <p className={styles.intro}>{doc.intro}</p>
      {doc.sections.map((section) => (
        <section key={section.heading} className={styles.section}>
          <h2>{section.heading}</h2>
          {section.paragraphs?.map((p) => (
            <p key={p}>{p}</p>
          ))}
          {section.items ? (
            <ul>
              {section.items.map((item) => (
                <li key={item}>{item}</li>
              ))}
            </ul>
          ) : null}
        </section>
      ))}
    </main>
  )
}
