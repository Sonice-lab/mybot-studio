const options: Intl.DateTimeFormatOptions = {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
};

const dateTime = new Intl.DateTimeFormat('sv-SE', options);
const dateTimeWithSeconds = new Intl.DateTimeFormat('sv-SE', {
  ...options,
  second: '2-digit',
});

export function formatDateTime(iso: string | null | undefined): string {
  return formatDateTimeWith(iso, dateTimeWithSeconds);
}

export function formatDateTimeToMinute(iso: string, fallback = '-'): string {
  return formatDateTimeWith(iso, dateTime, fallback);
}

function formatDateTimeWith(
  iso: string | null | undefined,
  formatter: Intl.DateTimeFormat,
  fallback = '-',
): string {
  const timestamp = iso ? Date.parse(iso) : NaN;
  return Number.isNaN(timestamp) ? fallback : formatter.format(timestamp);
}
