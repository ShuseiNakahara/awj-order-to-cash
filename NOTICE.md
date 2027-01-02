# Third-party notices

## AdventureWorks sample databases

The following parts are derived from the AdventureWorks OLTP sample database
published by Microsoft in <https://github.com/microsoft/sql-server-samples>:

- the data model: schemas, table and column names and structure of 37 tables
  (db/migration/; every difference is listed in docs/database-design.md)
- the product taxonomy: the 37 product subcategories and their categories
  (db/seed/bootstrap_org.sql)
- product names, model families, colours, sizes and price levels
  (simulator/o2csim/catalog.py, db/seed/dev_sample.sql), e.g. "Road-150",
  "HL Road Handlebars", "AWC Logo Cap"; prices are converted to JPY and
  adjusted
- product numbers of most components, clothing and accessories, e.g.
  "HB-R956", "LJ-0192-M", and of the two bicycles in db/seed/dev_sample.sql;
  the other product numbers and all JAN codes are newly assigned
- reference values: the names of address, phone number and contact types
  (db/migration/V2__person_and_human_resources.sql), and the types and
  categories of special offers, e.g. "Volume Discount"
  (db/migration/V4__sales_and_finance.sql, simulator/o2csim/engine.py,
  simulator/o2csim/products.py)
- the AdventureWorks table names and the summaries of their descriptions,
  quoted in docs/database-design.md to compare the two schemas

AdventureWorks is licensed under the MIT License:

    Microsoft SQL Server Sample Code

    Copyright (c) Microsoft Corporation

    All rights reserved.

    MIT License.

    Permission is hereby granted, free of charge, to any person obtaining a copy
    of this software and associated documentation files (the "Software"), to deal
    in the Software without restriction, including without limitation the rights
    to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
    copies of the Software, and to permit persons to whom the Software is
    furnished to do so, subject to the following conditions:

    The above copyright notice and this permission notice shall be included in all
    copies or substantial portions of the Software.

    THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
    IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
    FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
    AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
    LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
    OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
    SOFTWARE.

"Adventure Works" is a fictitious company; "Adventure Works
Japan K.K." is likewise fictitious. All customer, employee and address data in
this repository is synthetic.

## MADR (Markdown Architectural Decision Records)

The following files are derived from MADR 4.0.0, published in
<https://github.com/adr/madr/tree/4.0.0>:

- docs/decisions/adr-template.md, adr-template-minimal.md, adr-template-bare.md
  and adr-template-bare-minimal.md: Japanese translations of the templates in
  template/. Most headings of the decision records in docs/decisions/
  come from them
- docs/decisions/0000-use-markdown-architectural-decision-records.md: the
  title and part of the considered options are translated from the record of
  the same name in template/; the rest is written for this repository
- docs/decisions/.markdownlint.yml: a copy of
  template/.markdownlint.yml with its comments translated into Japanese

MADR is dual-licensed under MIT OR CC0-1.0. This repository uses it under the
MIT License:

    MIT License

    Copyright (c) 2017-2022 Oliver Kopp, Olaf Zimmermann

    Permission is hereby granted, free of charge, to any person obtaining a copy
    of this software and associated documentation files (the "Software"), to deal
    in the Software without restriction, including without limitation the rights
    to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
    copies of the Software, and to permit persons to whom the Software is
    furnished to do so, subject to the following conditions:

    The above copyright notice and this permission notice shall be included in all
    copies or substantial portions of the Software.

    THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
    IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
    FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
    AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
    LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
    OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
    SOFTWARE.
