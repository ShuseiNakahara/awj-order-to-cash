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
  adjusted, and product numbers and JAN codes are newly assigned
- the AdventureWorks table names and the summaries of their descriptions,
  quoted in docs/database-design.md to compare the two schemas

AdventureWorks is licensed under the MIT License:

    Copyright (c) Microsoft Corporation.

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
