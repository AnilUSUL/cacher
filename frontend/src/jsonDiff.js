// Compare JSON values by property name and array index, not by whitespace or key order.
const missing = Symbol('missing');
const kind = value => Array.isArray(value) ? 'array' : value !== null && typeof value === 'object' ? 'object' : 'value';
function equal(a, b) {
  if (a === missing || b === missing || kind(a) !== kind(b)) return false;
  if (kind(a) === 'value') return a === b;
  const keys = Object.keys(a);
  return keys.length === Object.keys(b).length && keys.every(key => Object.hasOwn(b, key) && equal(a[key], b[key]));
}
export function sameJsonContent(before, after) {
  try { return equal(JSON.parse(before), JSON.parse(after)); }
  catch { return before === after; }
}
function lines(value, other, change, depth = 0, prefix = '', comma = '') {
  const indent = '  '.repeat(depth);
  const type = kind(value);
  if (other === missing || type !== kind(other)) {
    return JSON.stringify(value, null, 2).split('\n').map((text, i, all) => ({
      text: indent + (i === 0 ? prefix : '') + text + (i === all.length - 1 ? comma : ''), change,
    }));
  }
  if (type === 'value') return [{ text: indent + prefix + JSON.stringify(value) + comma, change: equal(value, other) ? '' : change }];
  const array = type === 'array';
  const keys = Object.keys(value);
  if (!keys.length) return [{ text: indent + prefix + (array ? '[]' : '{}') + comma, change: equal(value, other) ? '' : change }];
  return [
    { text: indent + prefix + (array ? '[' : '{'), change: '' },
    ...keys.flatMap((key, index) => lines(value[key], Object.hasOwn(other, key) ? other[key] : missing,
      change, depth + 1, array ? '' : JSON.stringify(key) + ': ', index < keys.length - 1 ? ',' : '')),
    { text: indent + (array ? ']' : '}') + comma, change: '' },
  ];
}
export function jsonDiff(before, after) {
  try {
    const a = JSON.parse(before), b = JSON.parse(after);
    return { before: lines(a, b, 'removed'), after: lines(b, a, 'added') };
  } catch {
    // Existing cache content may be text/XML. Display it safely as text.
    return {
      before: before.split('\n').map(text => ({ text, change: before === after ? '' : 'removed' })),
      after: after.split('\n').map(text => ({ text, change: before === after ? '' : 'added' })),
    };
  }
}
