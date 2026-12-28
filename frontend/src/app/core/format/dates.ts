const TIME_ZONE = 'America/Sao_Paulo';

const dateTimeParts = new Intl.DateTimeFormat('pt-BR', {
  timeZone: TIME_ZONE,
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});

const offsetParts = new Intl.DateTimeFormat('en-US', {
  timeZone: TIME_ZONE,
  timeZoneName: 'longOffset',
});

export interface UtcPeriod {
  from?: string;
  to?: string;
}

export function formatDateTime(instant: string): string {
  const part = partsOf(instant);
  return `${part('day')}/${part('month')}/${part('year')} ${part('hour')}:${part('minute')}`;
}

export function formatDate(instant: string): string {
  const part = partsOf(instant);
  return `${part('day')}/${part('month')}/${part('year')}`;
}

// a api usa período semiaberto em utc, então o último dia escolhido vira o início do dia seguinte
export function dayRangeToUtc(firstDay: string | null, lastDay: string | null): UtcPeriod {
  const period: UtcPeriod = {};
  if (firstDay) {
    period.from = startOfDay(firstDay, 0);
  }
  if (lastDay) {
    period.to = startOfDay(lastDay, 1);
  }
  return period;
}

function partsOf(instant: string): (type: Intl.DateTimeFormatPartTypes) => string {
  const parts = dateTimeParts.formatToParts(new Date(instant));
  return (type) => parts.find((part) => part.type === type)?.value ?? '';
}

// o deslocamento vem do próprio fuso naquela data, para não quebrar se o horário de verão voltar
function startOfDay(day: string, plusDays: number): string {
  const [year, month, date] = day.split('-').map(Number);
  const midnightAsUtc = Date.UTC(year, month - 1, date + plusDays);
  const guess = midnightAsUtc - offsetMinutesAt(midnightAsUtc + 12 * 3_600_000) * 60_000;
  const instant = midnightAsUtc - offsetMinutesAt(guess) * 60_000;
  return new Date(instant).toISOString();
}

function offsetMinutesAt(instant: number): number {
  const name = offsetParts.formatToParts(new Date(instant)).find((part) => part.type === 'timeZoneName');
  const match = /GMT([+-])(\d{2}):(\d{2})/.exec(name?.value ?? '');
  if (!match) {
    return 0;
  }
  const minutes = Number(match[2]) * 60 + Number(match[3]);
  return match[1] === '-' ? -minutes : minutes;
}
