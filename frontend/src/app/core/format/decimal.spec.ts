import {
  difference,
  fitsMoney,
  fitsQuantity,
  fitsUnit,
  formatMoney,
  formatQuantity,
  formatQuantityWithoutUnit,
  parseDecimal,
  toApiNumber,
  toDecimalInput,
} from './decimal';

const NBSP = '\u00a0';

describe('decimal', () => {
  describe('parseDecimal', () => {
    it.each([
      ['1.234,567', '1234.567'],
      ['10', '10'],
      ['0,5', '0.5'],
      ['2,50', '2.5'],
      ['007', '7'],
      [' 12,3 ', '12.3'],
      ['1.000.000', '1000000'],
    ])('should read %s as %s', (input, expected) => {
      expect(parseDecimal(input)).toBe(expected);
    });

    it.each(['abc', '1,2,3', '1.23,4', '', ',5', '-1', '1.2345', '12.34'])(
      'should reject %j',
      (input) => {
        expect(parseDecimal(input)).toBeNull();
      },
    );
  });

  describe('fitsUnit', () => {
    it('should accept only integers in counted units', () => {
      expect(fitsUnit('3', 'UN')).toBe(true);
      expect(fitsUnit('3.5', 'UN')).toBe(false);
      expect(fitsUnit('3.5', 'CX')).toBe(false);
      expect(fitsUnit('3.5', 'PCT')).toBe(false);
    });

    it('should accept up to three decimals in fractional units', () => {
      expect(fitsUnit('0.125', 'KG')).toBe(true);
      expect(fitsUnit('0.125', 'L')).toBe(true);
      expect(fitsUnit('0.125', 'M')).toBe(true);
      expect(fitsUnit('0.1255', 'KG')).toBe(false);
    });
  });

  it('should limit quantities to 11 integer digits and 3 decimals', () => {
    expect(fitsQuantity('99999999999.999')).toBe(true);
    expect(fitsQuantity('999999999999')).toBe(false);
    expect(fitsQuantity('1.1234')).toBe(false);
  });

  it('should limit money to 11 integer digits and 4 decimals', () => {
    expect(fitsMoney('99999999999.9999')).toBe(true);
    expect(fitsMoney('999999999999')).toBe(false);
    expect(fitsMoney('1.12345')).toBe(false);
  });

  describe('difference', () => {
    it.each([
      ['10.5', '3.25', '7.25'],
      ['0', '0.001', '-0.001'],
      ['99999999999.999', '0.001', '99999999999.998'],
      ['3', '3', '0'],
      ['0.1', '0.2', '-0.1'],
    ])('should compute %s - %s = %s without floating point', (counted, balance, expected) => {
      expect(difference(counted, balance)).toBe(expected);
    });
  });

  it('should convert the canonical string to the number sent to the api', () => {
    expect(toApiNumber('1234.567')).toBe(1234.567);
  });

  it('should format quantities with the decimals of the unit', () => {
    expect(formatQuantity(2.5, 'KG')).toBe('2,5');
    expect(formatQuantity(0.125, 'KG')).toBe('0,125');
    expect(formatQuantity(1234, 'UN')).toBe('1.234');
  });

  it('should turn a number from the api into the text typed in a field, which parses back to it', () => {
    expect(toDecimalInput(65.9)).toBe('65,9');
    expect(toDecimalInput(1234.125)).toBe('1234,125');
    expect(toDecimalInput(0)).toBe('0');
    expect(toDecimalInput(null)).toBe('');
    expect(parseDecimal(toDecimalInput(99999999999.9999))).toBe('99999999999.9999');
  });

  it('should format a quantity without unit, with up to three decimals and an optional sign', () => {
    expect(formatQuantityWithoutUnit(2.5)).toBe('2,5');
    expect(formatQuantityWithoutUnit(1234.125)).toBe('1.234,125');
    expect(formatQuantityWithoutUnit(1.5, { signed: true })).toBe('+1,5');
    expect(formatQuantityWithoutUnit(-2, { signed: true })).toBe('-2');
    expect(formatQuantityWithoutUnit(0, { signed: true })).toBe('0');
  });

  it('should format money in reais with two to four decimals', () => {
    expect(formatMoney(152340.5)).toBe(`R$${NBSP}152.340,50`);
    expect(formatMoney(0.045)).toBe(`R$${NBSP}0,045`);
  });
});
