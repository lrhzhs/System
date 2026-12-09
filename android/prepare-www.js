// Copies the web app (../workout) into www/ for the Android build.
const fs = require('fs'), path = require('path');
const src = path.join(__dirname, '..', 'workout'), dst = path.join(__dirname, 'www');
fs.rmSync(dst, { recursive: true, force: true });
fs.cpSync(src, dst, { recursive: true, filter: f => !/README\.md$|sw\.js$/.test(f) });
console.log('www ready from', src);
