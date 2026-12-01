// k6 --summary-export 결과에서 setup_data(로컬 측정 계정 토큰)를 제거한다. 커밋 전 필수.
// 사용: node loadtest/strip-setup-data.mjs <결과 폴더>
import { readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const dir = process.argv[2];
let stripped = 0;
for (const f of readdirSync(dir).filter(n => n.endsWith('.json') && !n.endsWith('.stub.json'))) {
  const path = join(dir, f);
  const json = JSON.parse(readFileSync(path, 'utf8'));
  if ('setup_data' in json) {
    delete json.setup_data;
    writeFileSync(path, JSON.stringify(json, null, 2));
    stripped++;
  }
}
console.log(`stripped setup_data from ${stripped} file(s) in ${dir}`);
