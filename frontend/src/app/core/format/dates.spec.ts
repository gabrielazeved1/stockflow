import { dayRangeToUtc, formatDate, formatDateTime } from './dates';

describe('dates', () => {
  it('should show instants in brasilia time', () => {
    expect(formatDateTime('2026-12-26T12:00:00Z')).toBe('26/12/2026 09:00');
    expect(formatDateTime('2026-12-27T02:30:00Z')).toBe('26/12/2026 23:30');
  });

  it('should show only the day in brasilia time', () => {
    expect(formatDate('2026-12-27T02:30:00Z')).toBe('26/12/2026');
  });

  it('should turn a day range into a half open utc period ending the next day', () => {
    expect(dayRangeToUtc('2026-12-01', '2026-12-31')).toEqual({
      from: '2026-12-01T03:00:00.000Z',
      to: '2027-01-01T03:00:00.000Z',
    });
  });

  it('should read the offset of that day instead of assuming minus three hours', () => {
    // em dezembro de 2018 havia horário de verão em são paulo
    expect(dayRangeToUtc('2018-12-01', '2018-12-01')).toEqual({
      from: '2018-12-01T02:00:00.000Z',
      to: '2018-12-02T02:00:00.000Z',
    });
  });

  it('should accept an open range', () => {
    expect(dayRangeToUtc('2026-12-01', null)).toEqual({ from: '2026-12-01T03:00:00.000Z' });
    expect(dayRangeToUtc(null, '2026-12-31')).toEqual({ to: '2027-01-01T03:00:00.000Z' });
    expect(dayRangeToUtc(null, null)).toEqual({});
  });
});
