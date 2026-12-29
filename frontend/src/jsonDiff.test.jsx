import { describe, it, expect } from 'vitest';
import { render, screen } from '@testing-library/react';
import { jsonDiff, sameJsonContent } from './jsonDiff.js';
import ChangePreview from './components/ChangePreview.jsx';

describe('JSON comparison', () => {
  it('detects unchanged nested JSON independently of key order but preserves array order and types', () => {
    expect(sameJsonContent('{"b":2,"a":{"x":1,"y":[true,null]}}', '{"a":{"y":[true,null],"x":1},"b":2}')).toBe(true);
    expect(sameJsonContent('[1,2]', '[2,1]')).toBe(false);
    expect(sameJsonContent('{"x":1}', '{"x":"1"}')).toBe(false);
    expect(sameJsonContent('{}', '[]')).toBe(false);
  });
  it('marks added, removed and changed nested values while ignoring object order', () => {
    const diff = jsonDiff('{"removed":1,"nested":{"a":1,"same":true}}', '{"nested":{"same":true,"a":2},"added":[3]}');
    expect(diff.before.filter(l => l.change).map(l => l.text).join('\n')).toContain('"removed": 1');
    expect(diff.before.filter(l => l.change).map(l => l.text).join('\n')).toContain('"a": 1');
    expect(diff.after.filter(l => l.change).map(l => l.text).join('\n')).toContain('"a": 2');
    expect(diff.after.filter(l => l.change).map(l => l.text).join('\n')).toContain('"added": [');
    expect([...diff.before, ...diff.after].filter(l => l.change).some(l => l.text.includes('same'))).toBe(false);
    const same = jsonDiff('{"b":2,"a":1}', '{ "a": 1, "b": 2 }');
    expect([...same.before, ...same.after].every(l => !l.change)).toBe(true);
  });
  it('compares array positions, null values, container replacement and non-JSON content', () => {
    for (const [a, b] of [['[1,2]', '[2,1]'], ['null', '{}'], ['{}', '[]'], ['{"a":{}}', '{"a":1}'], ['old text', '{"new":true}']]) {
      const diff = jsonDiff(a, b);
      expect(diff.before.some(l => l.change === 'removed')).toBe(true);
      expect(diff.after.some(l => l.change === 'added')).toBe(true);
    }
  });
  it('renders accessible red/green changes and escapes HTML content', () => {
    const pending = { id: 'p', cacheId: 7, reason: 'Test', expiresAt: '2030-01-01', beforeContent: '{"value":"old"}', afterContent: '{"value":"<img src=x onerror=alert(1)>"}' };
    render(<ChangePreview canUpdate pending={pending} serviceCode="MERSIS" />);
    expect(screen.getByLabelText('Önceki JSON farkları').querySelector('.diff-removed')).toHaveTextContent('old');
    const after = screen.getByLabelText('Yeni JSON farkları');
    expect(after.querySelector('.diff-added')).toHaveTextContent('<img src=x onerror=alert(1)>');
    expect(after.querySelector('img')).toBeNull();
  });
});
