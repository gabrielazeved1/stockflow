import { FormControl } from '@angular/forms';
import { passwordValidator } from './password';

function errorsOf(value: string) {
  return new FormControl(value, passwordValidator()).errors;
}

describe('passwordValidator', () => {
  it('should accept from 10 characters up to 72 bytes', () => {
    expect(errorsOf('a'.repeat(10))).toBeNull();
    expect(errorsOf('a'.repeat(72))).toBeNull();
  });

  it('should refuse fewer than 10 characters, counting an emoji as one', () => {
    expect(errorsOf('a'.repeat(9))).toEqual({ password: true });
    expect(errorsOf('😀'.repeat(9))).toEqual({ password: true });
  });

  it('should refuse more than 72 bytes in utf-8, even with few characters', () => {
    expect(errorsOf('a'.repeat(73))).toEqual({ password: true });
    // cada ç ocupa 2 bytes: 37 deles somam 74
    expect(errorsOf('ç'.repeat(37))).toEqual({ password: true });
    expect(errorsOf('ç'.repeat(36))).toBeNull();
  });

  it('should leave the empty field to the required validator', () => {
    expect(errorsOf('')).toBeNull();
  });
});
