import { useTranslation } from 'react-i18next'
import { Reveal } from '../../shared/motion/Reveal'
import { SplitTitle } from '../../shared/motion/SplitTitle'
import { Waveform } from '../../shared/motion/Waveform'
import { buttonClass, LinkButton } from '../../shared/ui/Button'
import styles from './LandingPage.module.css'

const TOOLS = ['trim', 'speed', 'fade', 'volume', 'normalize'] as const
const STEPS = ['upload', 'edit', 'download'] as const

export function LandingPage() {
  const { t } = useTranslation()
  return (
    <div className={styles.page}>
      <section className={styles.hero}>
        <SplitTitle />
        <p className={styles.subtitle}>{t('hero.subtitle')}</p>
        <Waveform className={styles.heroWave} bars={64} highlightFrom={28} highlightTo={35} />
        <div className={styles.actions}>
          <LinkButton to="/register" variant="primary">
            {t('hero.cta')}
          </LinkButton>
          <a className={`${buttonClass('ghost', undefined, true)}`} href="#tools">
            {t('hero.ctaSecondary')}
          </a>
        </div>
      </section>

      <section id="tools" className={styles.section}>
        <Reveal>
          <h2 className={styles.heading}>{t('features.title')}</h2>
        </Reveal>
        <div className={styles.tools}>
          {TOOLS.map((tool, i) => (
            <Reveal key={tool} index={i} className={styles.tool}>
              <h3>{t(`features.${tool}.title`)}</h3>
              <p>{t(`features.${tool}.text`)}</p>
            </Reveal>
          ))}
        </div>
      </section>

      <section className={styles.section}>
        <Reveal>
          <h2 className={styles.heading}>{t('steps.title')}</h2>
        </Reveal>
        <ol className={styles.steps}>
          {STEPS.map((step, i) => (
            <li key={step}>
              <Reveal index={i} className={styles.step}>
                <span className={styles.number}>{i + 1}</span>
                <div>
                  <h3>{t(`steps.${step}.title`)}</h3>
                  <p>{t(`steps.${step}.text`)}</p>
                </div>
              </Reveal>
            </li>
          ))}
        </ol>
      </section>
    </div>
  )
}
