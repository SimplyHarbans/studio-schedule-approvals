export function nok(minor) {
  const digits = String(minor).padStart(3, '0');
  return 'NOK ' + digits.slice(0, -2) + '.' + digits.slice(-2);
}

