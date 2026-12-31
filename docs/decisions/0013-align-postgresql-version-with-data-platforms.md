---
status: accepted
date: 2026-12-31
---

# PostgreSQL のメジャーバージョンをデータ基盤に合わせる

## 背景と課題

本システムのスキーマは、Databricks Lakebase Postgres と Snowflake Postgres への移行を想定しています ([プラットフォーム互換性](../platform-compatibility.md))。これまでは PostgreSQL 16 のコア機能だけを使用する規約を設けていましたが、16 に固定する理由は記録していませんでした。

Dependabot は、公開されている最新の 19 への更新を提案しました。どのメジャーバージョンを使用するべきでしょうか。

## 判断の基準

- 想定する移行先の両方で利用できる
- 新しい機能を利用でき、サポート期間が長く残っている
- 開発、CI、文書で同じ版を使用できる

## 検討した選択肢

- 両プラットフォームが対応する最新の版 (18)
- PostgreSQL の最新の版 (19)
- 従来の版 (16)

## 決定

採用した選択肢: 「両プラットフォームが対応する最新の版 (18)」。移行先の両方で利用できる版のうち、最も新しいためです。

2026年12月31日時点の対応状況は次のとおりです。

| プラットフォーム             | 対応するメジャーバージョン | 出典                                                                                                             |
| ---------------------------- | -------------------------- | ---------------------------------------------------------------------------------------------------------------- |
| Databricks Lakebase Postgres | 16、17、18、19             | [Postgres version support](https://docs.databricks.com/aws/en/oltp/projects/postgres-version-support)            |
| Snowflake Postgres           | 16、17、18                 | [Snowflake Postgres の概要](https://docs.snowflake.com/ja/user-guide/snowflake-postgres/about#postgres-versions) |

Docker Compose、CI、文書の前提条件を、すべて 18 に統一します。18 より古い版での動作は保証しません。

### 更新の方法

両プラットフォームが次のメジャーバージョンに対応した時点で、手動で更新します。Dependabot では、PostgreSQL のメジャーバージョンの更新を対象外とします。

### 影響

- 利点: CI で検証した版を、そのまま移行先で選択できる
- 欠点: 両プラットフォームの対応状況を手動で確認する必要がある
- 欠点: 16 で作成した Docker のボリュームは、18 では使用できない。データを残す場合は、更新の前に `pg_dump` で出力する
