import { useTranslation } from 'react-i18next'
import { useAuth } from '../../shared/auth/AuthProvider'
import { Reveal } from '../../shared/motion/Reveal'
import { SplitTitle } from '../../shared/motion/SplitTitle'
import { buttonClass, LinkButton } from '../../shared/ui/Button'
import { StemDemo } from './StemDemo'
import styles from './LandingPage.module.css'

const FEATURES = ['separate', 'edit', 'mix', 'voice'] as const
const TOOLS = [
  'trim',
  'speed',
  'pitch',
  'fade',
  'volume',
  'normalize',
  'denoise',
  'gate',
  'eq',
  'compressor',
  'echo',
  'chorus',
  'reverse',
  'loop',
] as const
const STEPS = ['upload', 'work', 'download'] as const

export function LandingPage() {
  const { t } = useTranslation()
  const signedIn = useAuth().status === 'signedIn'
  const main = (
    <LinkButton to={signedIn ? '/clips' : '/register'} variant="primary">
      {t(signedIn ? 'home.open' : 'home.start')}
    </LinkButton>
  )

  return (
    <div className={styles.page}>
      <section className={styles.hero}>
        <SplitTitle />
        <p className={styles.headline}>{t('home.headline')}</p>
        <p className={styles.subtitle}>{t('home.subtitle')}</p>
        <div className={styles.actions}>
          {main}
          <a className={buttonClass('ghost', undefined, true)} href="#features">
            {t('home.more')}
          </a>
        </div>
        <StemDemo />
      </section>

      <section id="features" className={styles.section}>
        <Reveal>
          <h2 className={styles.heading}>{t('home.features.title')}</h2>
        </Reveal>
        <div className={styles.features}>
          {FEATURES.map((feature, i) => (
            <Reveal key={feature} index={i % 2} className={styles.feature}>
              <span className={`${styles.art} ${styles[feature]}`} aria-hidden="true">
                <i />
                <i />
                <i />
                <i />
                <i />
              </span>
              <h3>{t(`home.features.${feature}.title`)}</h3>
              <p>{t(`home.features.${feature}.text`)}</p>
            </Reveal>
          ))}
        </div>
      </section>

      <section className={styles.section}>
        <Reveal>
          <h2 className={styles.heading}>{t('home.tools')}</h2>
        </Reveal>
        <ul className={styles.tools}>
          {TOOLS.map((tool, i) => (
            <li key={tool}>
              <Reveal index={i % 7}>
                <span className={styles.chip}>{t(`editor.${tool}.title`)}</span>
              </Reveal>
            </li>
          ))}
        </ul>
      </section>

      <section className={styles.section}>
        <Reveal>
          <h2 className={styles.heading}>{t('home.steps.title')}</h2>
        </Reveal>
        <ol className={styles.steps}>
          {STEPS.map((step, i) => (
            <li key={step}>
              <Reveal index={i} className={styles.step}>
                <span className={styles.number}>{i + 1}</span>
                <h3>{t(`home.steps.${step}.title`)}</h3>
                <p>{t(`home.steps.${step}.text`)}</p>
              </Reveal>
            </li>
          ))}
        </ol>
      </section>

      <Reveal className={styles.closing}>
        <h2>{t('home.closing.title')}</h2>
        <p>{t('home.closing.text')}</p>
        {main}
      </Reveal>
    </div>
  )
}
