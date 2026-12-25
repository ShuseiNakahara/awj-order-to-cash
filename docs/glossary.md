# 用語集

本リポジトリの文書で使用する用語と、対応する英語の一覧です。英語が複数ある場合は、`/` で区切ります。各表は、用語の Unicode 文字順に並べています。

## 業務・会計

具体例は[ドメインモデル](domain-model.md)、データベースの状態値との対応は[データベース設計](database-design.md#業務用語とデータベースの対応)に記載しています。

### 受注と出荷

| 用語 | 英語 | 意味 |
| --- | --- | --- |
| テリトリー | sales territory | 営業部門が担当する地域の区分 |
| 与信 | credit control / credit management | 未回収のまま取引できる金額を、得意先ごとに管理すること |
| 与信保留 | credit hold | 与信限度額を超過した受注の確定を止め、与信管理者の判断を待つ状態 |
| 与信限度額 | credit limit | 未回収のまま取引できる金額の上限 |
| 仕切価格 | dealer price / wholesale price | メーカーや卸売業者が、販売店に適用する価格。得意先ごとの価格表で管理する |
| 出荷基準 | revenue recognition on shipment | 商品を出荷した日に売上を計上する方式 |
| 分納 | partial shipment / split delivery | 1 件の受注を複数回に分けて出荷すること |
| 受注〜入金 | Order-to-Cash (O2C) | 注文を受けてから代金を回収するまでの業務 |
| 受注残 | order backlog | 受注した商品のうち、出荷していない分 |
| 打切 | short close | 受注残を出荷せずに、受注を完了とすること |
| 月次締め | fiscal period close / month-end close | 1 か月分の会計数値を確定し、以後の変更を禁止する処理 |
| 特売 | special offer | 商品、期間、数量の条件を満たす注文に適用する値引。数量値引や、販売終了品の処分値引を含む |
| 納期 | due date (受注) | 得意先が商品の受取を希望する日。請求書の due date は支払期日を示す |
| 計上日 | posting date | 会計上の売上として記録する日付 |

### 請求

| 用語 | 英語 | 意味 |
| --- | --- | --- |
| インボイス制度 | Qualified Invoice System | 消費税の仕入税額控除に、所定の事項を記載した請求書 (適格請求書) の保存を求める日本の制度 |
| 支払期日 | due date / payment due date (請求書) | 得意先が代金を支払う期限の日 |
| 締め請求 | periodic billing | 締日までの出荷を 1 枚の請求書に集約する方式 |
| 締日 | closing date / cutoff date | 請求の対象期間を区切る日 |
| 赤伝 | credit memo / credit note | 返品などによる減額を、負の金額で記載した伝票 |
| 軽減税率 | reduced tax rate | 飲食料品などに適用する 8% の消費税率 |
| 都度請求 | per-shipment billing | 出荷ごとに請求書を発行する方式 |

### 入金と債権

| 用語 | 英語 | 意味 |
| --- | --- | --- |
| でんさい (電子記録債権) | electronically recorded monetary claim | 電子記録により発生・譲渡する金銭債権。手形の代わりに使用する |
| 前受金 | payment on account / advance payment | 対応する請求書が存在しない入金 |
| 名寄せ | record matching / entity resolution | 表記の異なるデータから、同一の得意先を特定すること |
| 回収日数 | days sales outstanding (DSO) | 売上の計上から代金の回収までに要する平均日数 |
| 売掛金 | accounts receivable (AR) | 商品を販売し、まだ受け取っていない代金 |
| 振込手数料 | bank transfer fee | 振込時に銀行へ支払う手数料。得意先が支払額から控除する場合がある |
| 未確認入金 | unidentified receipt | 振込名義から得意先を特定できていない入金 |
| 法人番号 | Corporate Number | 国税庁が法人に指定する 13 桁の番号 |
| 消込 | cash application / receipt application | 入金と請求書を対応付け、請求残を減らす作業 |
| 請求残 | open amount / outstanding balance | 請求額のうち、未回収の金額 |
| 貸倒れ | bad debt / write-off | 売掛金が回収できなくなること。損失として処理する (write-off) |

## データモデリング

具体例は[データエンジニアリング](data-engineering.md)に記載しています。

| 用語 | 英語 | 意味 |
| --- | --- | --- |
| SCD | slowly changing dimension | 時間とともに変化するディメンションの扱い方。Type 1 は上書きし、Type 2 は行を追加して履歴を残す |
| as-of 結合 | as-of join / point-in-time join | 指定した日付の時点で有効な行と結合すること |
| サロゲートキー | surrogate key | データベースが採番する、業務上の意味を持たないキー |
| ディメンション | dimension | 得意先や品目など、ファクトを集計する際の切り口となるテーブル |
| トランザクションファクト | transaction fact | 出来事 1 件を 1 行で記録するファクト |
| バスマトリクス | bus matrix | ファクトと、共有するディメンションの対応表 |
| ビジネスエンティティ | business entity | AdventureWorks で、住所や連絡先を持つ対象 (店舗、人) に共通する ID |
| ファクト | fact | 受注や出荷など、業務上の出来事と数値を記録するテーブル |
| ファンアウト | fan-out | 結合により行が複製され、合計が過大になる現象 |
| 処理時刻 | processing time | データベースに記録した時刻 |
| 半加算メジャー | semi-additive measure | 得意先別には合計できるが、日付方向には合計できない数値。残高が該当する |
| 商品モデル | product model | 色やサイズだけが異なる商品をまとめた単位 |
| 定期スナップショット | periodic snapshot | 日次の残高など、一定間隔の状態を記録するファクト |
| 有効期間 | effective dating / valid time | 行が有効な期間を、開始日と終了日の列で表す方式。本リポジトリでは終了日を期間に含む |
| 業務キー | business key / natural key | 得意先コード (`account_number`) など、業務で使用するキー |
| 業務日付 | business date / event time | 出来事が業務上発生した日付 |
| 楽観ロック | optimistic locking | 更新時に行の版数を比較し、他者の更新との衝突を検出する方式 |
| 概念データモデル | conceptual data model | 業務で扱う対象と関係を、業務の用語で表したモデル |
| 物理データモデル | physical data model | 特定のデータベースに合わせ、列の型や制約まで定めたモデル |
| 監査列 | audit columns | 行の作成・更新の時刻と実行者を記録する列 |
| 粒度 | grain | テーブルの 1 行が表す単位 |
| 累積スナップショット | accumulating snapshot | 受注から入金までなど、1 件の進行状況を 1 行で表し、段階が進むたびに更新するファクト |
| 論理データモデル | logical data model | 対象をテーブルに分割し、キーと関係を定めたモデル |

## データ取得

変更 1 件の流れは「[変更 1 件が Kafka に届くまで](data-engineering.md#変更-1-件が-kafka-に届くまで)」に記載しています。

| 用語 | 英語 | 意味 |
| --- | --- | --- |
| Debezium | Debezium | 変更を受信し、Kafka のメッセージに変換するソフトウェア |
| Kafka | Apache Kafka | メッセージを保存し、複数のプログラムに配信する基盤 |
| WAL | write-ahead log | PostgreSQL が、障害からの復旧に備えて変更を記録するログ |
| outbox | transactional outbox | ドメインイベントを業務データと同時にデータベースへ保存し、後から送信する方式。保存先のテーブルも指す |
| ウォーターマーク | watermark / high-water mark | 増分抽出で、どこまで取得したかを示す基準時刻 |
| コネクタ | connector | どのデータベースの変更をどのトピックに送信するかを定める、Debezium の設定 |
| トピック | topic | Kafka がメッセージを種類別に保存する場所 |
| ドメインイベント | domain event | 「出荷した」「入金を登録した」など、業務上の出来事を示すメッセージ |
| 増分抽出 | incremental extraction | 前回の取得以降に変更された行だけを取得する方式 |
| 変更データキャプチャ | change data capture (CDC) | データベースの追加、更新、削除を 1 件ずつ取得する方式 |
| 論理レプリケーション | logical replication | PostgreSQL が、WAL に記録した変更を外部に送信する機能 |

## ソフトウェアアーキテクチャ

採用の理由は [ADR-0003](decisions/0003-use-c4-model-for-architecture-diagrams.md) に記載しています。

| 用語 | 英語 | 意味 |
| --- | --- | --- |
| C4 モデル | C4 model | ソフトウェアの構造を、システム、コンテナ、コンポーネント、コードの 4 段階の詳しさで図示する方法 |
| コンテナ | container | C4 モデルで、個別に動作するアプリケーションまたはデータストアを指す。Docker のコンテナとは異なる |
| コンテナ図 | container diagram | 1 つのシステムを構成するコンテナと、その間の通信を示す図 |

## 静的解析

対象の言語と使用するツールは [ADR-0004](decisions/0004-choose-linters-and-formatters.md) に記載しています。

| 用語 | 英語 | 意味 |
| --- | --- | --- |
| formatter | formatter | コードの書式を自動で統一するツール |
| linter | linter | コードを実行せずに、誤りや問題のある書き方を検出するツール |
| 型検査 | type checking | 値の型と使い方の矛盾を、実行前に検出すること |
| 静的解析 | static analysis | プログラムを実行せずに、コードを検査すること |
