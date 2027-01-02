---
status: accepted
date: 2026-12-24
---

# 重要な決定を MADR で記録する

> 2027年1月2日に、記録の対象を「設計上の重要な決定」から、分野を問わない「重要な決定」に改めました。開発ツールと規約の決定も記録している実態と、MADR の方針に合わせるためです。

## 背景と課題

本リポジトリでは、[adr.github.io](https://adr.github.io/) に従って Architectural Decision Records (ADR) を運用します。ADR は、重要な決定 1 件を、理由とともに記録する文書です。

adr.github.io は複数の書式を紹介しており、いずれか 1 つを義務付けてはいません。どの書式と置き場所を使用するかを決める必要があります。

## 検討した選択肢

- [MADR](https://adr.github.io/madr/) 4.0.0: Markdown Architectural Decision Records
- [Michael Nygard のテンプレート](http://thinkrelevance.com/blog/2011/11/15/documenting-architecture-decisions): 表題、状態、背景、決定、影響の 5 項目
- [Y-Statement](https://www.infoq.com/articles/sustainable-architectural-design-decisions): 決定を定型の 1 文で表す書式
- 独自の書式

## 決定

採用した選択肢: 「MADR 4.0.0」。検討した選択肢とその長所・短所を記録する項目があり、採用しなかった理由も後から確認できるためです。書式、ファイル名、置き場所のいずれも、MADR の例と推奨事項に従います。

本リポジトリでの適用方法は次のとおりです。

- 対象は、システムの設計に限らず、開発ツール、規約、図の記法などの重要な決定とする。MADR も、[重要な決定であれば分野を問わず記録できる](https://github.com/adr/madr/blob/4.0.0/docs/index.md)としている。影響が 1 つのモジュールに収まり、容易に変更できる選択は対象とせず、理由をコミットメッセージに書く
- 本文は、見出しを含めて日本語で記述する。フロントマターの項目名と状態の値 (`accepted` など) は、MADR の表記のまま使用する
- `docs/decisions/NNNN-title-with-dashes.md` に置く。`NNNN` は連番、表題は英小文字とハイフンで表す
- 決定を変えるときは、新しい ADR を追加し、元の ADR の `status` を `superseded by ADR-NNNN` に変更する

### 影響

- 利点: MADR を知る読者は、説明を読まずに構成を理解できる
- 利点: 状態と日付をフロントマターに書くため、ツールで集計できる
- 欠点: 見出しを日本語に訳しているため、英語の見出しを前提とするツールは使用できない
