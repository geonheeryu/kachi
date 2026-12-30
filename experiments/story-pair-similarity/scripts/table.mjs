// 마크다운 표 출력
export const table = (title, header, lines) => console.log(`## ${title}\n\n| ${header.join(' | ')} |\n|${' --- |'.repeat(header.length)}\n${lines.map(l => `| ${l.join(' | ')} |`).join('\n')}\n`);
