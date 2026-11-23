import { Link } from 'react-router';
import { useEvent, useEventId } from '../../shared/hooks/useEventData';
import { useEventFacts } from '../../shared/hooks/useEventFacts';
import { useI18n } from '../../shared/i18n/context';
import type { DemoEvent } from '../../shared/types';
import { Poster } from '../../shared/ui/Poster';
import styles from './Neo.module.css';
import { NeoError, NeoLoading } from './NeoStates';
import { neoPaths } from './paths';

export function NeoEventPage() {
  const event = useEvent(useEventId());
  return (
    <div className={styles.page}>
      {event.status === 'loading' && <NeoLoading lines={5} />}
      {event.status === 'error' && <NeoError error={event.error} retry={event.retry} />}
      {event.status === 'success' && <NeoEventDetails event={event.data} />}
    </div>
  );
}

function NeoEventDetails({ event }: { event: DemoEvent }) {
  const { t } = useI18n();
  const facts = useEventFacts(event);
  return (
    <article className={styles.eventLayout}>
      <Link to={neoPaths.home} className={styles.backLink}>
        ← {t('event.back')}
      </Link>
      <div className={styles.eventPosterWrap}>
        <Poster event={event} variant="neon" className={styles.eventPoster} />
      </div>
      <div className={styles.eventInfo}>
        <span className={styles.cardCategory}>{t(`category.${event.category}`)}</span>
        <h1 className={styles.eventTitle}>{event.title}</h1>
        <dl className={styles.facts}>
          <div>
            <dt>{t('event.date')}</dt>
            <dd>{facts.date}</dd>
          </div>
          <div>
            <dt>{t('event.time')}</dt>
            <dd>
              {facts.time} <small>({t('event.timezone')})</small>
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
        <h2 className={styles.subTitle}>{t('event.about')}</h2>
        <p className={styles.description}>{facts.description}</p>
        <h2 className={styles.subTitle}>{t('event.prices')}</h2>
        <ul className={styles.zoneList}>
          {facts.zones.map((zone) => (
            <li key={zone.id}>
              <span className={styles.zoneDot} data-zone={zone.id} aria-hidden="true" />
              {zone.name}
              <strong>{zone.price}</strong>
            </li>
          ))}
        </ul>
      </div>
      <div className={styles.buyBar}>
        <span className={styles.buyPrice}>{facts.priceFrom}</span>
        <Link to={neoPaths.seats(event.id)} className={styles.buttonPrimary}>
          {t('event.buy')}
        </Link>
      </div>
    </article>
  );
}
