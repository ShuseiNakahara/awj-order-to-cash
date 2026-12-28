---
status: accepted
date: 2026-12-25
---

# 言語ごとに linter と formatter を定める

## 背景と課題

本リポジトリは、Java、Python、SQL を中心に 10 以上の言語で構成されています。導入済みの静的解析は `docs/decisions/` の markdownlint の設定だけで、CI では実行していません。書式の統一と誤りの検出は、作成者の注意に依存しています。

どの言語を、どの linter と formatter の対象にするべきでしょうか。

## 判断の基準

- モダンで、普及しており、信頼性が高い
- 誤りの検出を優先し、書式の検査は formatter に任せる
- Git の `pre-commit` フックと CI で同じ結果になる
- 複数の言語で共用でき、管理するツールの数を抑えられる

既存のコードへの影響は基準に含めません。後方互換性を保つ必要がまだなく、整形による差分の量は問題にならないためです。

## 検討した選択肢

- 言語ごとに専用のツールを選び、共用できるものは共用する
- SonarQube に集約する

言語ごとの候補は、「選択肢の長所と短所」に記載します。

## 決定

採用した選択肢: 「言語ごとに専用のツールを選び、共用できるものは共用する」。外部のサービスに依存せず、Git の `pre-commit` フックと CI で同じように検査できるためです。

| 対象             | linter                                    | formatter                          |
| ---------------- | ----------------------------------------- | ---------------------------------- |
| Java             | Error Prone                               | google-java-format (Spotless 経由) |
| Python           | Ruff、ty (型検査)                         | Ruff                               |
| SQL              | SQLFluff                                  | SQLFluff                           |
| シェルスクリプト | ShellCheck                                | shfmt                              |
| Dockerfile       | hadolint                                  | なし                               |
| OpenAPI          | Redocly CLI                               | Prettier                           |
| GitHub Actions   | actionlint、zizmor                        | Prettier                           |
| その他の YAML    | なし                                      | Prettier                           |
| JSON             | なし                                      | Prettier                           |
| XML (`pom.xml`)  | なし                                      | sortPom (Spotless 経由)            |
| TOML             | Tombi                                     | Tombi                              |
| Markdown         | markdownlint-cli2、textlint               | Prettier                           |
| Mermaid          | 公式の `mermaid` パッケージによる構文解析 | なし                               |

### 設定

次の項目以外は、各ツールの既定値を使用します。

| ツール            | 設定                                                                                                                           | 理由                                                                                                 |
| ----------------- | ------------------------------------------------------------------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------- |
| Ruff              | `I`、`ANN`、`PGH`、`PYI` を追加する                                                                                            | import の順序を揃え、型注釈の省略と `Any` の明示を禁止する                                           |
| ty                | 全ルールをエラーにする                                                                                                         | 型を可能な限り厳しく検査する                                                                         |
| SQLFluff          | 行長を 120 文字にする                                                                                                          | `COMMENT` 文と制約が長い                                                                             |
| SQLFluff          | `RF04` (キーワードを名前に使うことの禁止) を除外する                                                                           | `name` などの列名は AdventureWorks に準拠している ([ADR-0002](0002-follow-adventureworks-schema.md)) |
| SQLFluff          | psql 変数を登録する                                                                                                            | 登録しないと、変数を含むファイルを解析できない                                                       |
| ShellCheck        | `check-set-e-suppressed` と `check-extra-masked-returns` を追加する                                                            | `set -e` の下で、コマンドの失敗が見逃される箇所を検出する                                            |
| shfmt             | 字下げを空白 2 つにする                                                                                                        | 既存のスクリプトに合わせる                                                                           |
| Redocly CLI       | `recommended` から `operation-4xx-response` を除外する                                                                         | エラーは、全操作で `default` 応答として定義している                                                  |
| Redocly CLI       | `recommended` から `no-server-example.com` を除外する                                                                          | ローカル環境での実行を前提とし、サーバーの URL は `localhost` である                                 |
| markdownlint-cli2 | `MD013` (行長) を除外する                                                                                                      | 1 段落を 1 行で書いている                                                                            |
| textlint          | `preset-ja-technical-writing` を使用し、「適格請求書発行事業者」「電子記録債権」「仕入税額控除」を漢字の連続の制限から除外する | 正式な制度用語である                                                                                 |

### 対象外

- Properties と dotenv: 合計 18 行であり、検査の効果が小さい
- Java に埋め込まれた SQL: [ADR-0009](0009-use-jpa-for-data-access.md) で大部分を JPA に置き換えた。残る SQL は少数である

### 影響

- 利点: 書式の議論と手作業の整形が不要になる
- 利点: Prettier、Spotless、Ruff、SQLFluff、Tombi がそれぞれ複数の役割を担い、ツールの数を抑えられる
- 欠点: 実行環境として、Java と Python に加えて Node.js が必要になる。ただし、Node.js は pre-commit が自動で導入する
- 欠点: SQLFluff は `SET LOCAL app.principal` を解析できない。`SELECT set_config(...)` に置き換えるため、適用済みのマイグレーションのチェックサムが変わる
- 欠点: SQLFluff は `$$` で囲まれた PL/pgSQL を検査しない。該当部分の誤りは、`scripts/test-db.sh` の実行で検出する
- 欠点: Ruff と ty は、`json.loads` の戻り値のような暗黙の `Any` が伝わることを検出しない。API の応答には、受け取る箇所で型を定義する
- 欠点: Mermaid の検査には、小さなスクリプトの作成が必要になる。図の配置の崩れは検出できない

### 確認方法

Git の `pre-commit` フックでコミット前に検査し、違反があればコミットを中止します。フックは省略できるため、CI でも全ツールを実行し、違反があれば失敗させます。フックの設定は [pre-commit](https://pre-commit.com/) で管理し、CI も同じ設定を使用します。テストの CI は Markdown だけの変更では実行されないため、検査は別のワークフロー (`lint.yml`) に分けます。

## 選択肢の長所と短所

指摘の件数は、2026年12月25日時点のリポジトリの複製で試した結果です。

### 言語ごとに専用のツールを選び、共用できるものは共用する

- 利点: 各言語で最も普及したツールを選べる
- 利点: 外部のアカウントが不要である
- 欠点: ツールごとに設定とバージョンを管理する必要がある

採用しなかった主な候補は次のとおりです。

| 対象       | 候補                 | 採用しなかった理由                                                   |
| ---------- | -------------------- | -------------------------------------------------------------------- |
| Java       | Checkstyle           | 最も普及しているが、主な対象が書式と命名であり、formatter と重複する |
| Java       | PMD                  | 指摘の過半数が波括弧の省略だった                                     |
| Java       | SpotBugs             | 目的が Error Prone と重なる。試用はしていない                        |
| Java       | palantir-java-format | google-java-format より普及していない                                |
| Python     | basedpyright         | 最も厳しく検査できるが、開発元を Ruff と揃えることを優先した         |
| Python     | mypy                 | 最も普及しているが、ty のほうが高速で、開発元が Ruff と同じである    |
| SQL        | Squawk               | 主な目的が、稼働中のデータベースを安全に変更することである           |
| SQL        | pgFormatter          | 整形だけに対応する                                                   |
| Dockerfile | dockerfmt            | 普及しておらず、1.0.0 の公開から日が浅い                             |
| OpenAPI    | Spectral             | `openIdConnect` 方式のスコープを、全 51 操作で未定義と誤検出した     |
| YAML       | yamllint             | 指摘の大半が書式であり、formatter と重複する                         |
| YAML、JSON | Biome                | Prettier のほうが普及している                                        |
| TOML       | Taplo                | 最新版が2025年5月23日の公開で、更新が停滞している                    |
| Markdown   | rumdl                | 1.0 に達していない                                                   |
| Mermaid    | Maid                 | 誤りのある ER 図を正常と判定した                                     |
| Mermaid    | mermaid-cli          | 画像を生成するためのブラウザが必要である                             |

### SonarQube に集約する

- 利点: 複数の言語のバグ、脆弱性、重複を 1 か所で確認できる
- 中立: VS Code の拡張機能 (旧 SonarLint) は、個人の補助として併用できる
- 欠点: 拡張機能だけでは CI で検査を強制できず、SonarQube Cloud などの導入が別に必要になる
- 欠点: formatter の代わりにならない

## 補足情報

ツールの導入と既存の指摘の修正は、この決定の後に実施します。README の手順は、箇条書きを「である」調とする textlint の既定のルールに合わせて書き換えます。
