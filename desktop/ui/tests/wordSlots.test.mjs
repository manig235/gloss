// review/WordSlotsTest.kt와 같은 사례로 TS 포팅을 확인한다.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {split, join, isWordCorrect, edit, backspaceTarget} from '../src/wordSlots.ts';

const idiom = ['look', 'forward', 'to'];

test('공백으로만 나눈다', () => {
  assert.deepEqual(split(' look  forward to '), idiom);
  assert.deepEqual(split('well-known'), ['well-known']);
  assert.deepEqual(split('don’t mind'), ['don’t', 'mind']);
});
test('빈 칸은 건너뛰고 공백 하나로 잇는다', () => {
  assert.equal(join(['look', '', ' to ']), 'look to');
  assert.equal(join(['', '']), '');
});
test('대소문자·따옴표·대시는 봐주고 오타는 안 봐준다', () => {
  assert.ok(isWordCorrect("Don't", 'don’t'));
  assert.ok(isWordCorrect('well-known', 'well‑known'));
  assert.ok(!isWordCorrect('forwrd', 'forward'));
  assert.ok(!isWordCorrect('', 'to'));
});
test('맞힌 칸은 다음 칸으로', () => {
  assert.deepEqual(edit(['loo', '', ''], 0, 'look', idiom), {slots: ['look', '', ''], focus: 1});
  assert.equal(edit(['lo', '', ''], 0, 'loo', idiom).focus, 0);
  assert.equal(edit(['look', 'forward', 't'], 2, 'to', idiom).focus, 2);
  assert.equal(edit(['looks', '', ''], 0, 'look', idiom).focus, 0);
});
test('친 공백은 버리고 다음 칸으로', () => {
  assert.deepEqual(edit(['lok', '', ''], 0, 'lok ', idiom), {slots: ['lok', '', ''], focus: 1});
  assert.deepEqual(edit(['', '', ''], 0, ' ', idiom), {slots: ['', '', ''], focus: 0});
  assert.deepEqual(edit(['look', 'forward', 'to'], 2, 'to ', idiom), {slots: idiom, focus: 2});
});
test('붙여넣기는 칸에 나눠 넣는다', () => {
  assert.deepEqual(edit(['', '', ''], 0, 'look forward to', idiom), {slots: idiom, focus: 2});
  assert.deepEqual(edit(['', ''], 0, 'a b c', ['x', 'y']).slots, ['a', 'bc']);
});
test('빈 칸에서 지우기는 앞 칸으로', () => {
  assert.equal(backspaceTarget(['look', 'forward', ''], 2), 1);
  assert.equal(backspaceTarget(['look', 'f', ''], 1), 1);
  assert.equal(backspaceTarget(['', '', ''], 0), 0);
});
