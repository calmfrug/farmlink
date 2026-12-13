const POSITIVE_INTEGER = /^[1-9]\d*$/;

export function isEntityId(value: string): boolean {
  return POSITIVE_INTEGER.test(value) && Number.isSafeInteger(Number(value));
}
