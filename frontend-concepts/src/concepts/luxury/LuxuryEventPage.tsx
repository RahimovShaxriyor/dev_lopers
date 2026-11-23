import { Link } from 'react-router';
import { useEvent, useEventId } from '../../shared/hooks/useEventData';
import { useEventFacts } from '../../shared/hooks/useEventFacts';
import { useI18n } from '../../shared/i18n/context';
import type { DemoEvent } from '../../shared/types';
import { Poster } from '../../shared/ui/Poster';
import styles from './Luxury.module.css';
import { LuxuryError, LuxuryLoading } from './LuxuryStates';
import { luxuryPaths } from './paths';

export function LuxuryEventPage() {
  const event = useEvent(useEventId());
  return (
    <div className={styles.page}>
      {event.status === 'loading' && <LuxuryLoading lines={4} />}
      {event.status === 'error' && <LuxuryError error={event.error} retry={event.retry} />}
      {event.status === 'success' && <Details event={event.data} />}
    </div>
  );
}

function Details({ event }: { event: DemoEvent }) {
  const { t } = useI18n();
  const facts = useEventFacts(event);
  return (
    <article className={styles.eventLayout}>
      <div className={styles.eventPosterWrap}>
        <Poster event={event} variant="paper" className={styles.eventPoster} />
      </div>
      <div className={styles.eventInfo}>
        <Link to={luxuryPaths.home} className={styles.back}>
          ← {t('event.back')}
        </Link>
        <span className={styles.meta}>{t(`category.${event.category}`)}</span>
        <h1 className={styles.pageTitle}>{event.title}</h1>
        <dl className={styles.factLine}>
          <div>
            <dt>{t('event.date')}</dt>
            <dd>{facts.date}</dd>
          </div>
          <div>
            <dt>{t('event.time')}</dt>
            <dd>
              {facts.time}
              <small> · {t('event.timezone')}</small>
            </dd>
          </div>
          <div>
            <dt>{t('event.venue')}</dt>
            <dd>{facts.place}</dd>
          </div>
          <div>
            <dt>{t('event.duration')}</dt>
            <dd>{facts.duration}</dd>
          </div>
        </dl>
        <p className={styles.lead}>{facts.description}</p>
        <h2 className={styles.smallTitle}>{t('event.prices')}</h2>
        <ul className={styles.priceTable}>
          {facts.zones.map((zone) => (
            <li key={zone.id}>
              <span>{zone.name}</span>
              <span className={styles.dots} aria-hidden="true" />
              <span>{zone.price}</span>
            </li>
          ))}
        </ul>
        <div className={styles.purchase}>
          <span className={styles.price}>{facts.priceFrom}</span>
          <Link to={luxuryPaths.seats(event.id)} className={styles.button}>
            {t('event.buy')} <span aria-hidden="true">→</span>
          </Link>
        </div>
      </div>
    </article>
  );
}
