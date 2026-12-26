/* Stylised human anatomy v2: front + back, one shape per muscle group, with detail lines
   and a light sheen. Muscle ids match free-exercise-db tags (spaces → underscore).
   The left side is drawn; the right side is mirrored around x = 100. */
const ANATOMY = (() => {
  const M = (id, d, mirror = true) => ({id, d, mirror});

  const SIL = // left half silhouette
    'M100,54 C95,54 92,55 91,60 L90,64 C84,67 74,68 64,72 C52,76 47,84 46,96 C45,106 45,114 46,122 ' +
    'C44,136 42,150 41,160 C39,176 37,192 35,206 C34,212 32,218 32,224 C30,232 31,240 34,244 C38,246 41,240 41,232 ' +
    'C42,226 43,218 45,210 C49,196 53,180 56,164 C59,152 61,140 63,128 L65,118 C66,140 67,160 69,178 ' +
    'C70,190 68,200 66,212 C63,232 62,256 63,280 C64,296 67,308 68,318 C66,336 65,356 67,374 C68,388 69,398 69,406 ' +
    'C66,412 64,418 66,422 C70,425 80,425 84,422 C85,416 84,410 83,404 C84,390 86,372 86,356 C86,342 86,330 87,320 ' +
    'C90,300 94,280 96,262 C97,250 98,240 100,236 Z';

  const front = [
    M('neck', 'M93,56 C94,62 97,68 99,72 L96,73 C93,68 91,63 91,58 Z'),
    M('traps', 'M91,62 C86,66 76,69 66,72 C74,73 84,72 92,70 Z'),
    M('shoulders', 'M66,73 C55,76 48,84 47,96 C46,104 47,111 49,116 C53,110 57,103 60,96 C63,88 68,81 75,77 C72,75 69,74 66,73 Z'),
    M('chest', 'M99,82 C93,79 85,76 77,77 C70,80 65,88 63,98 C63,107 67,113 75,116 C83,118 92,117 99,113 Z'),
    M('biceps', 'M49,119 C46,128 45,138 46,148 C48,153 52,155 56,154 C59,146 61,136 62,126 C61,120 60,116 59,113 C55,114 52,116 49,119 Z'),
    M('forearms', 'M45,158 C42,170 39,184 37,198 C36,204 36,208 37,212 L42,213 C46,200 51,186 55,172 C56,166 56,160 55,157 C52,158 48,158 45,158 Z'),
    M('abdominals', 'M89,121 Q89,119 91,119 L97,119 Q98,119 98,121 L98,131 Q98,133 96,133 L91,133 Q89,133 89,131 Z ' +
      'M89,138 Q89,136 91,136 L96,136 Q98,136 98,138 L98,148 Q98,150 96,150 L91,150 Q89,150 89,148 Z ' +
      'M89,155 Q89,153 91,153 L96,153 Q98,153 98,155 L98,165 Q98,167 96,167 L91,167 Q89,167 89,165 Z ' +
      'M90,172 Q90,170 92,170 L96,170 Q98,170 98,172 L98,196 C94,194 91,188 90,180 Z'),
    M('abdominals', 'M86,120 C80,119 74,118 69,116 C68,132 68,150 70,166 C72,178 76,186 82,192 C85,186 86,176 86,166 Z'),
    M('abductors', 'M70,192 C66,198 64,206 64,216 C66,222 68,226 70,228 C72,216 75,206 80,198 Z'),
    M('adductors', 'M99,214 C94,214 89,212 86,210 C87,228 90,246 95,262 C97,256 98,248 99,240 Z'),
    M('quadriceps', 'M82,204 C74,210 68,222 66,240 C64,258 65,278 69,296 C71,304 75,310 80,312 C84,310 88,304 90,296 C93,282 95,268 95,256 C91,238 87,222 82,204 Z'),
    M('calves', 'M71,326 C67,342 66,358 68,374 C70,386 72,394 74,398 L78,398 C80,388 82,374 83,360 C84,346 83,334 82,326 C78,328 74,328 71,326 Z'),
  ];
  const frontDet = [
    'M76,80 C78,92 82,104 90,112',                 // pec fibres
    'M58,84 C57,92 55,100 52,108',                  // deltoid heads
    'M54,124 C54,134 53,144 52,152',                // biceps
    'M47,166 C45,178 42,190 40,202',                // forearm
    'M77,122 C76,140 77,160 80,180',                // oblique edge
    'M78,222 C77,250 77,276 78,300',                // rectus femoris
    'M89,270 C87,286 85,298 82,308',                // vastus medialis
    'M76,334 C75,350 75,366 76,384',                // shin
  ];

  const back = [
    M('neck', 'M94,54 L106,54 L108,66 C103,64 97,64 92,66 Z', false),
    M('lats', 'M70,104 C66,122 67,142 71,160 C75,172 84,182 94,188 C96,178 97,168 97,158 C96,148 94,140 90,132 C84,126 78,120 72,112 Z'),
    M('middle_back', 'M73,90 C78,92 84,98 88,106 C90,112 90,118 88,124 C82,122 76,116 72,108 C70,102 70,96 73,90 Z'),
    M('traps', 'M100,58 C96,60 93,62 91,63 C84,67 75,70 66,74 C74,78 81,84 86,92 C91,102 96,114 100,126 Z'),
    M('shoulders', 'M66,74 C55,77 48,85 47,97 C46,105 47,112 49,117 C53,110 57,102 61,95 C65,88 71,83 79,80 C75,77 70,75 66,74 Z'),
    M('lower_back', 'M92,140 C95,138 97,137 99,136 L99,200 C95,200 91,199 88,198 C87,182 88,164 92,140 Z'),
    M('triceps', 'M49,119 C45,128 44,140 46,150 C49,155 53,156 57,154 C60,144 62,134 62,124 C61,118 60,114 58,112 C55,114 52,116 49,119 Z'),
    M('forearms', 'M45,158 C42,170 39,184 37,198 C36,204 36,208 37,212 L42,213 C46,200 51,186 55,172 C56,166 56,160 55,157 C52,158 48,158 45,158 Z'),
    M('abductors', 'M84,194 C76,193 69,196 66,204 C65,210 66,214 68,216 C72,208 78,202 86,200 Z'),
    M('glutes', 'M99,202 C92,200 85,200 79,202 C70,208 66,218 67,230 C69,242 77,250 88,250 C94,250 98,246 99,240 Z'),
    M('hamstrings', 'M70,254 C66,270 66,288 70,304 C72,310 76,314 80,314 C84,312 88,306 91,298 C94,284 96,268 96,254 C90,258 80,258 70,254 Z'),
    M('adductors', 'M97,254 C96,266 95,278 94,288 C97,282 99,274 99,264 Z'),
    M('calves', 'M70,322 C63,336 62,352 66,366 C69,374 73,378 77,376 C82,372 85,362 86,350 C87,338 85,328 82,322 C78,324 74,324 70,322 Z'),
  ];
  const backDet = [
    'M58,86 C57,94 55,102 52,110',                  // rear deltoid
    'M53,126 C53,136 52,146 51,152',                // triceps
    'M47,166 C45,178 42,190 40,202',                // forearm
    'M78,128 C80,144 84,160 90,176',                // lat fibres
    'M83,206 C80,220 80,234 84,246',                // glute
    'M82,262 C82,280 82,296 81,310',                // hamstring split
    'M76,330 C75,344 75,358 76,370',                // calf heads
    'M78,378 C78,388 78,396 77,404',                // achilles
  ];

  const NAMES = {
    neck: 'Neck', traps: 'Traps', shoulders: 'Shoulders', chest: 'Chest', biceps: 'Biceps', triceps: 'Triceps',
    forearms: 'Forearms', abdominals: 'Abs & Obliques', lats: 'Lats', middle_back: 'Middle back',
    lower_back: 'Lower back', glutes: 'Glutes', abductors: 'Abductors', adductors: 'Adductors',
    quadriceps: 'Quadriceps', hamstrings: 'Hamstrings', calves: 'Calves',
  };
  const ALL = Object.keys(NAMES);
  const MIR = ' transform="translate(200,0) scale(-1,1)"';
  const both = (tag, mirror = true) => tag + (mirror ? tag.replace('/>', MIR + '/>') : '');

  function figure(list, det, label, mini, gid) {
    const mus = list.map(m => both(`<path class="mus" data-m="${m.id}" d="${m.d}"/>`, m.mirror)).join('');
    const shine = list.map(m => both(`<path d="${m.d}"/>`, m.mirror)).join('');
    const lines = mini ? '' : det.map(d => both(`<path d="${d}"/>`)).join('');
    return `<g>
      <ellipse class="sil-o" cx="100" cy="34" rx="15" ry="19"/>${both(`<path class="sil-o" d="${SIL}"/>`)}
      <ellipse class="sil" cx="100" cy="34" rx="15" ry="19"/>${both(`<path class="sil" d="${SIL}"/>`)}
      ${mus}
      <g class="an-shine" fill="url(#${gid})" pointer-events="none">${shine}</g>
      ${lines ? `<g class="an-det" pointer-events="none">${lines}</g>` : ''}
      ${label ? `<text class="lbl" x="100" y="440" text-anchor="middle">${label}</text>` : ''}</g>`;
  }
  /* svg(): full front+back map. Pass {mini:true} for thumbnails (no labels, no detail lines). */
  let N = 0;
  function svg(opts = {}) {
    const mini = !!opts.mini, gid = 'anShine' + (++N);
    return `<svg class="body-svg${mini ? ' mini' : ''}" viewBox="0 0 400 446" xmlns="http://www.w3.org/2000/svg" role="img" aria-label="Muscle map, front and back">
      <defs><linearGradient id="${gid}" x1="0" y1="0" x2=".35" y2="1">
        <stop offset="0" stop-color="#fff" stop-opacity=".30"/><stop offset=".42" stop-color="#fff" stop-opacity="0"/>
        <stop offset="1" stop-color="#000" stop-opacity=".28"/></linearGradient></defs>
      ${figure(front, frontDet, mini ? '' : 'FRONT', mini, gid)}
      <g transform="translate(200,0)">${figure(back, backDet, mini ? '' : 'BACK', mini, gid)}</g></svg>`;
  }
  const key = s => String(s || '').replace(/ /g, '_');
  return {svg, NAMES, ALL, key};
})();
