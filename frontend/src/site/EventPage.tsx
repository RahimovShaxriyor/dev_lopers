import { m, useReducedMotion, useScroll, useTransform } from 'motion/react';
import { Link } from 'react-router';
import type { EventDto, SeatDto } from '../api/types';
import { categoryOf, eventImages } from '../shared/domain/afisha';
import { formatMoney } from '../shared/domain/format';
import { priceTiers } from '../shared/domain/seating';
import { useEvent, useEventId, useSeats } from '../shared/hooks/useApiData';
import { useEventFacts } from '../shared/hooks/useEventFacts';
import { useDocumentTitle } from '../shared/hooks/usePageChrome';
import { useI18n } from '../shared/i18n/context';
import { EventImage } from '../shared/ui/EventImage';
import { paths } from './paths';
import styles from './Site.module.css';
import { ErrorPanel, Loading, PageShell } from './States';

export function EventPage() {
  const eventId = useEventId();
  const event = useEvent(eventId);
  const seats = useSeats(eventId);
  if (event.status === 'loading') {
    return <Loading tall />;
  }
  if (event.status === 'error') {
    return (
      <PageShell>
        <ErrorPanel error={event.error} retry={event.retry} />
      </PageShell>
    );
  }
  return (
    <Details
      event={event.data}
      seats={seats.status === 'success' ? seats.data : null}
      seatsError={seats.status === 'error' ? { error: seats.error, retry: seats.retry } : null}
    />
  );
}

function Details({
  event,
  seats,
  seatsError,
}: {
  event: EventDto;
  seats: SeatDto[] | null;
  /** The seats did not load: the prices panel shows the error with a retry, never "no seats". */
  seatsError: { error: Error; retry: () => void } | null;
}) {
  const { t, locale } = useI18n();
  const facts = useEventFacts(event);
  const reducedMotion = useReducedMotion();
  const { scrollY } = useScroll();
  // the poster moves slower than the page: parallax depth
  const posterY = useTransform(scrollY, [0, 600], [0, 180]);
  const posterScale = useTransform(scrollY, [0, 600], [1.05, 1.2]);
  useDocumentTitle(`${event.title} — Chipta`);
  const category = categoryOf(event.category);
  const hasAgeLimit = typeof event.ageLimit === 'number' && event.ageLimit > 0;
  const lineup = (event.lineup ?? []).filter((artist) => artist.trim() !== '');

  const tiers = seats ? priceTiers(seats) : [];
  const available = seats?.filter((seat) => seat.status === 'AVAILABLE').length ?? 0;
  const cheapest = tiers.length > 0 ? tiers[tiers.length - 1] : undefined;
  const bookable = event.status === 'PUBLISHED' && available > 0;
  const accent = { ['--accent' as string]: facts.palette[0], ['--accent-2' as string]: facts.palette[1] };

  const currency = seats?.[0]?.currency;
  const buy = seatsError || seats === null ? null : bookable ? (
    <Link to={paths.seats(event.id)} className={styles.button}>
      {t('event.buy')}
    </Link>
  ) : (
    <p className={styles.muted}>
      {event.status !== 'PUBLISHED' ? t('event.notBookable') : seats && seats.length > 0 ? t('event.soldOut') : t('event.noSeats')}
    </p>
  );

  return (
    <article style={accent}>
      <header className={styles.eventHero}>
        <m.div className={styles.eventBackdrop} style={reducedMotion ? undefined : { y: posterY, scale: posterScale }}>
          <EventImage
            seed={event.id}
            palette={facts.palette}
            src={eventImages(event.imageUrl)?.cover ?? null}
            className={styles.heroPoster}
            eager
          />
        </m.div>
        <div className={styles.heroShade} aria-hidden="true" />
        <div className={styles.eventHeroContent}>
          <Link to={paths.home} className={styles.back}>
            ← {t('event.back')}
          </Link>
          {(category || hasAgeLimit) && (
            <div className={styles.cardChips}>
              {category && (
                <span className={styles.cardCategory}>
                  <span className="visually-hidden">{t('event.category')}: </span>
                  {t(`category.${category}`)}
                </span>
              )}
              {hasAgeLimit && (
                <span className={styles.cardBadge}>
                  <span className="visually-hidden">{t('event.ageLimit')}: </span>
                  {event.ageLimit}+
                </span>
              )}
            </div>
          )}
          <h1 className={styles.heroTitle}>{event.title}</h1>
          <p className={styles.heroMeta}>
            {facts.date} · {facts.time} · {facts.venue}
          </p>
        </div>
      </header>

      <div className={styles.eventBody}>
        <section className={styles.eventMain}>
          {facts.description && (
            <>
              <h2 className={styles.blockTitle}>{t('event.about')}</h2>
              <p className={styles.description}>{facts.description}</p>
            </>
          )}
          {lineup.length > 0 && (
            <>
              <h2 className={styles.blockTitle}>{t('event.lineup')}</h2>
              <ul className={styles.lineup}>
                {lineup.map((artist, index) => (
                  <li key={`${index}-${artist}`}>{artist}</li>
                ))}
              </ul>
            </>
          )}
          <dl className={styles.facts}>
            <div>
              <dt>{t('event.date')}</dt>
              <dd>{facts.date}</dd>
            </div>
            <div>
              <dt>{t('event.time')}</dt>
              <dd>
                {facts.time} <small>{t('event.timezone')}</small>
              </dd>
            </div>
            <div>
              <dt>{t('event.venue')}</dt>
              <dd>{facts.venue}</dd>
            </div>
          </dl>
        </section>
        <aside className={styles.ticketPanel}>
          <h2 className={styles.blockTitle}>{t('event.prices')}</h2>
          {seatsError ? (
            <ErrorPanel error={seatsError.error} retry={seatsError.retry} />
          ) : seats === null ? (
            <Loading />
          ) : tiers.length > 0 ? (
            <ul className={styles.zones}>
              {tiers.map((tier) => (
                <li key={tier.priceMinor} data-rank={tier.rank}>
                  <span className={styles.tierDot} data-rank={tier.rank} aria-hidden="true" />
                  <strong>{formatMoney(tier.priceMinor, locale, currency)}</strong>
                </li>
              ))}
            </ul>
          ) : null}
          <div className={styles.panelBuy}>{buy}</div>
        </aside>
      </div>

      {/* on phones the buy button always stays on screen */}
      {bookable && cheapest && (
        <div className={styles.stickyBuy}>
          <span>{t('event.from', { price: formatMoney(cheapest.priceMinor, locale, currency) })}</span>
          {buy}
        </div>
      )}
    </article>
  );
}
