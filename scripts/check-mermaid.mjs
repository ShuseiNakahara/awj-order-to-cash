// 指定された Markdown ファイルの Mermaid 図を構文解析する。
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";

// pre-commit は mermaid をリポジトリの外にインストールするため、require() でしか参照できない
const require = createRequire(import.meta.url);
const { default: mermaid } = await import(require.resolve("mermaid"));

for (const file of process.argv.slice(2)) {
  const text = readFileSync(file, "utf8");
  for (const diagram of text.matchAll(/^```mermaid\n(.*?)^```/gms)) {
    const line = text.slice(0, diagram.index).split("\n").length;
    await mermaid.parse(diagram[1]).catch((error) => {
      console.error(`${file}:${line}: ${error.message}`);
      process.exitCode = 1;
    });
  }
}
