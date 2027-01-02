# 重要な決定

設計、開発ツール、規約などの重要な決定を、Architectural Decision Records (ADR) として 1 件ずつ記録しています。記録の対象は [ADR-0017](0017-record-any-important-decision.md)、書式と運用方法は [ADR-0000](0000-use-markdown-architectural-decision-records.md) で定めています。

| 番号                                                         | 決定                                                               |
| ------------------------------------------------------------ | ------------------------------------------------------------------ |
| [0000](0000-use-markdown-architectural-decision-records.md)  | 設計上の決定を MADR で記録する                                     |
| [0001](0001-use-java-for-api-and-python-for-simulator.md)    | API を Java、シミュレータを Python で実装する                      |
| [0002](0002-follow-adventureworks-schema.md)                 | データベースの構造を AdventureWorks に合わせる                     |
| [0003](0003-use-c4-model-for-architecture-diagrams.md)       | アーキテクチャの図に C4 モデルを使用する                           |
| [0004](0004-choose-linters-and-formatters.md)                | 言語ごとに linter と formatter を定める                            |
| [0005](0005-choose-security-scanners.md)                     | 資格情報、コード、依存関係の検査にセキュリティスキャナーを使用する |
| [0006](0006-limit-cyclomatic-complexity-with-lizard.md)      | lizard で関数の循環的複雑度を制限する                              |
| [0007](0007-write-explanations-in-japanese.md)               | 説明を日本語で、開発と運用の文字列を英語で記述する                 |
| [0008](0008-use-bpmn-for-business-process-diagrams.md)       | 業務フローの図に BPMN の基本記号を使用する                         |
| [0009](0009-use-jpa-for-data-access.md)                      | データアクセスに Spring Data JPA を使用する                        |
| [0010](0010-follow-google-aip-for-api-design.md)             | API の設計を Google の AIP に合わせる                              |
| [0011](0011-split-openapi-contract-by-domain.md)             | OpenAPI の契約を業務領域ごとに分割する                             |
| [0012](0012-use-conventional-commits.md)                     | コミットメッセージに Conventional Commits を使用する               |
| [0013](0013-align-postgresql-version-with-data-platforms.md) | PostgreSQL のメジャーバージョンをデータ基盤に合わせる              |
| [0014](0014-separate-python-sdk-from-simulator.md)           | API のクライアントを Python SDK として分離し、認証方式を統一する   |
| [0015](0015-log-in-with-authorization-code-and-pkce.md)      | 人のログインに認可コードグラントと PKCE を使用する                 |
| [0016](0016-authenticate-github-actions-without-secrets.md)  | GitHub Actions を、シークレットを使用せずに認証する                |
| [0017](0017-record-any-important-decision.md)                | 設計に限らず、重要な決定を ADR に記録する                          |

新しい ADR は、次のいずれかのテンプレートを `NNNN-title-with-dashes.md` に複製して作成します。`NNNN` は次の連番です。

- [adr-template.md](adr-template.md): 全項目と説明
- [adr-template-minimal.md](adr-template-minimal.md): 必須の項目と説明
- [adr-template-bare.md](adr-template-bare.md): 全項目。説明なし
- [adr-template-bare-minimal.md](adr-template-bare-minimal.md): 必須の項目。説明なし

テンプレートは [MADR 4.0.0](https://github.com/adr/madr/tree/4.0.0/template) (MIT または CC0-1.0) を日本語に訳したものです。著作権表示とライセンス条文は [NOTICE.md](../../NOTICE.md) に記載しています。MADR の解説は <https://adr.github.io/madr/>、ADR 全般の解説は <https://adr.github.io/> にあります。
