---
status: accepted
date: 2026-12-31
---

# コミットメッセージに Conventional Commits を使用する

## 背景と課題

コミットメッセージの形式を定めた規則はなく、`docs:` のような接頭辞を付けたものと付けないものが混在しています。言語だけは [ADR-0007](0007-write-explanations-in-japanese.md) で英語と定めています。

現在、コミットメッセージは、人よりも AI に多く読まれています。どの形式に統一するべきでしょうか。

## 判断の基準

- 変更履歴の生成やバージョンの決定などの自動化と、CI/CD のツールで利用できる
- AI が変更の種類と理由を読み取れる
- 形式を自動で検査できる

## 検討した選択肢

- Conventional Commits
- gitmoji
- 50/72 ルール

## 決定

採用した選択肢: 「[Conventional Commits 1.0.0](https://www.conventionalcommits.org/ja/v1.0.0/)」。対応する自動化と CI/CD のツールが多いためです。

加えて、50/72 ルールとともに広まった「変更の理由 (Why) を本文に書く」原則を取り入れます。差分からは変更の内容がわかりますが、理由はわからないためです。

### 本リポジトリの規則

Conventional Commits の仕様に加えて、次の規則を定めます。

- type は、commitlint の標準の設定が許可するものに限る
- scope の一覧は定めない
- description は小文字で始め、末尾にピリオドを付けない。1 行目は 100 文字以内とする
- 本文には、変更の理由を書く。誤字の修正や依存関係の更新のように、1 行目から理由が明らかな場合は省略できる

検査には [commitlint](https://commitlint.js.org/) と、その標準の設定である [`@commitlint/config-conventional`](https://github.com/conventional-changelog/commitlint/tree/master/%40commitlint/config-conventional) を使用します。本文とフッターの行長の検査だけは無効にします。Conventional Commits に行長の規則はなく、Dependabot の本文と URL が上限を超えるためです。

### 対象外

- 導入前のコミット: 履歴を書き換えない
- マージコミットと、`git revert` が生成する既定のメッセージ: commitlint が既定で検査から除外する
- 変更履歴の生成とバージョンの決定の自動化: 必要になった時点で検討する

### 影響

- 利点: コミットの一覧から、変更の種類と互換性の有無を判別できる
- 欠点: 導入前に複製したリポジトリでは、`pre-commit install` を再度実行する必要がある
- 欠点: `repo: local` のフックであるため、commitlint のバージョンは Dependabot の更新の対象にならない

### 確認方法

形式は、Git の `commit-msg` フックと CI で検査します。CI は、`main` に取り込まれていないコミットを対象とします。変更の理由が書かれているかどうかは機械的に判定できないため、レビューで確認します。

## 選択肢の長所と短所

### Conventional Commits

- 利点: 変更の種類と互換性の有無を、決まった書式で表せる
- 利点: Dependabot が対応しており、設定だけで形式を揃えられる
- 欠点: 1 つのコミットに複数の種類の変更を含めると、type を選びにくい

### gitmoji

- 利点: 変更の種類を、絵文字で視覚的に区別できる
- 欠点: AI が読む場合は、視覚的な区別の利点が小さい

### 50/72 ルール

- 利点: 規則が、1 行目を 50 文字、本文を 72 文字で改行するという行長だけで単純である
- 欠点: 変更の種類を表す書式がなく、自動化に利用できない
