// SPDX-License-Identifier: GPL-3.0-only
const picker = document.querySelector('.picker');
const master = document.querySelector('.master');
const result = document.querySelector('.result');
let row;
function status(label, value) {
  result.querySelector('small').textContent = label;
  result.querySelector('strong').textContent = value;
}
function closePicker() {
  picker.hidden = true;
  row?.focus({preventScroll: true});
}
master.onclick = () => {
  const on = master.getAttribute('aria-pressed') === 'false';
  master.setAttribute('aria-pressed', String(on));
  status('Remap key', on ? 'On' : 'Off');
};
for (const button of document.querySelectorAll('.gestures button')) {
  button.onclick = () => {
    row = button;
    picker.querySelector('b').textContent = row.querySelector('span').firstChild.data;
    picker.hidden = false;
    picker.querySelector('.dismiss').focus({preventScroll: true});
  };
}
picker.onclick = event => {
  if (!event.target.matches('button')) return;
  if (!event.target.matches('.dismiss')) {
    row.querySelector('small').textContent = event.target.textContent;
    status(picker.querySelector('b').textContent, event.target.textContent);
  }
  closePicker();
};
document.addEventListener('keydown', e => {
  if (e.key === 'Escape' && !picker.hidden) closePicker();
});
const panels = [
  ['Nothing Essential', 'Remap key', 'Use wireless pairing'],
  ['Developer options', 'Wireless debugging', 'Pair device with pairing code'],
  ['Essential key setup', 'Enter the six-digit pairing code', 'Enter code'],
  ['Accessibility', 'Essential button detector', 'Allow'],
  ['Essential key', 'Single press', 'Flashlight']
];
document.querySelectorAll('.steps details').forEach((step, i) => {
  step.addEventListener('toggle', () => {
    if (step.open) Array.from(document.querySelector('.mock').children).forEach((el, n) => {
      el.textContent = panels[i][n];
    });
  });
});
function showRestore() {
  if (location.hash === '#restore') document.getElementById('restore').open = true;
}
window.addEventListener('hashchange', showRestore);
showRestore();
