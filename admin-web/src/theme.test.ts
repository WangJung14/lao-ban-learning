import { describe, it, expect } from 'vitest';
import { colors } from './theme';
describe('brand baseline', () => {
  it('keeps approved background and action colors', () => {
    expect(colors.background).toBe('#FAF8F5');
    expect(colors.action).toBe('#C9362A');
  });
});
