/*
 * Adapted from side-quest-dev/aviator-verifier
 * Original source: src/utils/verifier.ts
 * https://github.com/side-quest-dev/aviator-verifier
 * Copyright (c) 2026 Brane Gojic (InfoBit Systems)
 * MIT License; see LICENSE-side-quest-dev.txt.
 * Adaptation: CryptoJS.SHA512 is supplied by the Android Java bridge
 * (MessageDigest SHA-512); the seed and crash-point calculation is retained.
 */
function verifyAviatorRound(serverSeed, clientSeed1, clientSeed2, clientSeed3) {
  const combined = `${serverSeed.trim()}${clientSeed1.trim()}${clientSeed2.trim()}${clientSeed3.trim()}`;
  const hash = Android.sha512(combined);
  const hex13 = hash.substring(0, 13);
  const decimal = parseInt(hex13, 16);
  const normalized = decimal / 0x10000000000000;
  const rawCrash = (97 / (1 - normalized)) / 100;
  let crashPoint;
  if (normalized < 0.01) crashPoint = 1.00;
  else crashPoint = Math.floor(rawCrash * 100) / 100;
  return { crashPoint, combined, hash, hex13, decimal, normalized, rawCrash };
}
document.getElementById('verify').addEventListener('click', () => {
  const values = ['server','c1','c2','c3'].map(id => document.getElementById(id).value);
  const error = document.getElementById('error');
  const output = document.getElementById('result');
  if (values.some(v => !v.trim())) { error.textContent = 'සියලු seed fields පුරවන්න.'; output.hidden = true; return; }
  try {
    const result = verifyAviatorRound(...values);
    error.textContent = '';
    output.hidden = false;
    output.innerHTML = '<div class="muted">Calculated crash point</div><div class="big">' + result.crashPoint.toFixed(2) + 'x</div>' +
      '<div class="key">SHA-512</div><div class="value">' + result.hash + '</div>' +
      '<div class="key">Combined seeds</div><div class="value"></div>';
    output.querySelectorAll('.value')[1].textContent = result.combined;
  } catch (e) { error.textContent = 'Verification failed: ' + String(e); output.hidden = true; }
});
