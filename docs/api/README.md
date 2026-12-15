# API Documentation

The optional Compose `api-docs` profile serves Knife4j through the Gateway.
Springdoc generates runtime API definitions from service controllers. Those
definitions are available only in the `dev` profile. The dev Gateway denies
business API requests by default, so Knife4j can browse the definitions while
interactive requests remain subject to Gateway and service authorization.
The notification service is exposed as the `通知服务` group at
`/openapi/notification/v3/api-docs`.
