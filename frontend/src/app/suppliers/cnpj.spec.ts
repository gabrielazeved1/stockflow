import { cnpjDigits, formatCnpj, isValidCnpj } from './cnpj';

// mesmos casos de CnpjValidatorTests, no backend
describe('isValidCnpj', () => {
  it.each(['11.222.333/0001-81', '11222333000181', ' 11.222.333/0001-81 ', '11 222 333 0001 81'])(
    'should accept a valid cnpj with or without punctuation: %j',
    (cnpj) => {
      expect(isValidCnpj(cnpj)).toBe(true);
    },
  );

  it.each(['00.000.000/0001-91', '33.000.167/0001-01'])('should accept other valid cnpjs: %j', (cnpj) => {
    expect(isValidCnpj(cnpj)).toBe(true);
  });

  it.each([
    '11222333000182',
    '11222333000191',
    '00000000000000',
    '11111111111111',
    '99999999999999',
    '1122233300018',
    '112223330001811',
    '1122233300018A',
    'ABCDEFGHIJKLMN',
    '11.222.333/0001-8',
  ])('should reject an invalid cnpj: %j', (cnpj) => {
    expect(isValidCnpj(cnpj)).toBe(false);
  });

  it.each(['', '   ', '../-'])('should reject text without digits: %j', (cnpj) => {
    expect(isValidCnpj(cnpj)).toBe(false);
  });
});

describe('formatCnpj', () => {
  it('should punctuate the fourteen digits the api returns', () => {
    expect(formatCnpj('11222333000181')).toBe('11.222.333/0001-81');
  });

  it('should leave anything else as it came', () => {
    expect(formatCnpj('1122233300018')).toBe('1122233300018');
  });
});

describe('cnpjDigits', () => {
  it('should keep only the digits typed', () => {
    expect(cnpjDigits(' 11.222.333/0001-81 ')).toBe('11222333000181');
  });
});
