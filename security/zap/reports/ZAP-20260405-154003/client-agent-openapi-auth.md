# ZAP Scanning Report

ZAP by [Checkmarx](https://checkmarx.com/).


## Summary of Alerts

| Risk Level | Number of Alerts |
| --- | --- |
| High | 0 |
| Medium | 0 |
| Low | 1 |
| Informational | 2 |




## Insights

| Level | Reason | Site | Description | Statistic |
| --- | --- | --- | --- | --- |
| Low | Exceeded High | http://client-service:8080 | Percentage of responses with status code 4xx | 99 % |
| Info | Informational |  | Percentage of network failures | 4 % |
| Info | Informational | http://client-service:8080 | Percentage of responses with status code 2xx | 5 % |
| Info | Informational | http://client-service:8080 | Percentage of endpoints with content type application/json | 100 % |
| Info | Informational | http://client-service:8080 | Percentage of endpoints with method DELETE | 21 % |
| Info | Informational | http://client-service:8080 | Percentage of endpoints with method GET | 58 % |
| Info | Informational | http://client-service:8080 | Percentage of endpoints with method PATCH | 7 % |
| Info | Informational | http://client-service:8080 | Percentage of endpoints with method POST | 7 % |
| Info | Informational | http://client-service:8080 | Percentage of endpoints with method PUT | 3 % |
| Info | Informational | http://client-service:8080 | Count of total endpoints | 51    |
| Info | Informational | http://client-service:8080 | Percentage of slow responses | 1 % |




## Alerts

| Name | Risk Level | Number of Instances |
| --- | --- | --- |
| Cross-Origin-Resource-Policy Header Missing or Invalid | Low | 5 |
| A Client Error response code was returned by the server | Informational | 50 |
| Non-Storable Content | Informational | Systemic |




## Alert Detail



### [ Cross-Origin-Resource-Policy Header Missing or Invalid ](https://www.zaproxy.org/docs/alerts/90004/)



##### Low (Medium)

### Description

Cross-Origin-Resource-Policy header is an opt-in header designed to counter side-channels attacks like Spectre. Resource should be specifically set as shareable amongst different origins.

* URL: http://client-service:8080/api/v1/clients/43
  * Node Name: `http://client-service:8080/api/v1/clients/43`
  * Method: `DELETE`
  * Parameter: `Cross-Origin-Resource-Policy`
  * Attack: ``
  * Evidence: ``
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients
  * Node Name: `http://client-service:8080/api/v1/clients`
  * Method: `GET`
  * Parameter: `Cross-Origin-Resource-Policy`
  * Attack: ``
  * Evidence: ``
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43
  * Node Name: `http://client-service:8080/api/v1/clients/43`
  * Method: `GET`
  * Parameter: `Cross-Origin-Resource-Policy`
  * Attack: ``
  * Evidence: ``
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/44/gdpr/a7ebec9d-12f3-4330-b1b2-37fa19748ef9
  * Node Name: `http://client-service:8080/api/v1/clients/44/gdpr/a7ebec9d-12f3-4330-b1b2-37fa19748ef9`
  * Method: `GET`
  * Parameter: `Cross-Origin-Resource-Policy`
  * Attack: ``
  * Evidence: ``
  * Other Info: ``
* URL: http://client-service:8080/api/v1/monitoring/inbox
  * Node Name: `http://client-service:8080/api/v1/monitoring/inbox`
  * Method: `GET`
  * Parameter: `Cross-Origin-Resource-Policy`
  * Attack: ``
  * Evidence: ``
  * Other Info: ``


Instances: 5

### Solution

Ensure that the application/web server sets the Cross-Origin-Resource-Policy header appropriately, and that it sets the Cross-Origin-Resource-Policy header to 'same-origin' for all web pages.
'same-site' is considered as less secured and should be avoided.
If resources must be shared, set the header to 'cross-origin'.
If possible, ensure that the end user uses a standards-compliant and modern web browser that supports the Cross-Origin-Resource-Policy header (https://caniuse.com/mdn-http_headers_cross-origin-resource-policy).

### Reference


* [ https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Headers/Cross-Origin-Embedder-Policy ](https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Headers/Cross-Origin-Embedder-Policy)


#### CWE Id: [ 693 ](https://cwe.mitre.org/data/definitions/693.html)


#### WASC Id: 14

#### Source ID: 3

### [ A Client Error response code was returned by the server ](https://www.zaproxy.org/docs/alerts/100000/)



##### Informational (High)

### Description

A response code of 400 was returned by the server.
This may indicate that the application is failing to handle unexpected input correctly.
Raised by the 'Alert on HTTP Response Code Error' script

* URL: http://client-service:8080/api/v1/clients/43/
  * Node Name: `http://client-service:8080/api/v1/clients/43/`
  * Method: `DELETE`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43/gdpr
  * Node Name: `http://client-service:8080/api/v1/clients/43/gdpr`
  * Method: `DELETE`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43/gdpr/
  * Node Name: `http://client-service:8080/api/v1/clients/43/gdpr/`
  * Method: `DELETE`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/computeMetadata/v1/
  * Node Name: `http://client-service:8080/computeMetadata/v1/`
  * Method: `DELETE`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/latest/meta-data/
  * Node Name: `http://client-service:8080/latest/meta-data/`
  * Method: `DELETE`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/metadata/instance
  * Node Name: `http://client-service:8080/metadata/instance`
  * Method: `DELETE`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/metadata/v1
  * Node Name: `http://client-service:8080/metadata/v1`
  * Method: `DELETE`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/opc/v1/instance/
  * Node Name: `http://client-service:8080/opc/v1/instance/`
  * Method: `DELETE`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/opc/v2/instance/
  * Node Name: `http://client-service:8080/opc/v2/instance/`
  * Method: `DELETE`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/openstack/latest/meta_data.json
  * Node Name: `http://client-service:8080/openstack/latest/meta_data.json`
  * Method: `DELETE`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080
  * Node Name: `http://client-service:8080`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/
  * Node Name: `http://client-service:8080/`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/7751920915030083634
  * Node Name: `http://client-service:8080/7751920915030083634`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api
  * Node Name: `http://client-service:8080/api`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/
  * Node Name: `http://client-service:8080/api/`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/6769779992289720464
  * Node Name: `http://client-service:8080/api/6769779992289720464`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1
  * Node Name: `http://client-service:8080/api/v1`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/
  * Node Name: `http://client-service:8080/api/v1/`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/1596437589426897186
  * Node Name: `http://client-service:8080/api/v1/1596437589426897186`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/
  * Node Name: `http://client-service:8080/api/v1/clients/`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43/
  * Node Name: `http://client-service:8080/api/v1/clients/43/`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43/7839421564719165016
  * Node Name: `http://client-service:8080/api/v1/clients/43/7839421564719165016`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43/actuator/health
  * Node Name: `http://client-service:8080/api/v1/clients/43/actuator/health`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43/export
  * Node Name: `http://client-service:8080/api/v1/clients/43/export`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43/export/
  * Node Name: `http://client-service:8080/api/v1/clients/43/export/`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/44
  * Node Name: `http://client-service:8080/api/v1/clients/44`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/44/
  * Node Name: `http://client-service:8080/api/v1/clients/44/`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/44/6237937202349341829
  * Node Name: `http://client-service:8080/api/v1/clients/44/6237937202349341829`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/44/gdpr
  * Node Name: `http://client-service:8080/api/v1/clients/44/gdpr`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `405`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/44/gdpr/
  * Node Name: `http://client-service:8080/api/v1/clients/44/gdpr/`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/44/gdpr/542087816623793333
  * Node Name: `http://client-service:8080/api/v1/clients/44/gdpr/542087816623793333`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/44/gdpr/a7ebec9d-12f3-4330-b1b2-37fa19748ef9/
  * Node Name: `http://client-service:8080/api/v1/clients/44/gdpr/a7ebec9d-12f3-4330-b1b2-37fa19748ef9/`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/6071927511039911467
  * Node Name: `http://client-service:8080/api/v1/clients/6071927511039911467`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/monitoring
  * Node Name: `http://client-service:8080/api/v1/monitoring`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/monitoring/
  * Node Name: `http://client-service:8080/api/v1/monitoring/`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/monitoring/6878659286494308216
  * Node Name: `http://client-service:8080/api/v1/monitoring/6878659286494308216`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/monitoring/inbox/
  * Node Name: `http://client-service:8080/api/v1/monitoring/inbox/`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43
  * Node Name: `http://client-service:8080/api/v1/clients/43 ()({firstName,lastName,dateOfBirth,gender,email,phone,address,city,state,country,postalCode})`
  * Method: `PATCH`
  * Parameter: ``
  * Attack: ``
  * Evidence: `400`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43
  * Node Name: `http://client-service:8080/api/v1/clients/43 ()({firstName,lastName,dateOfBirth,gender,email,phone,address,city,state,country,postalCode})`
  * Method: `PATCH`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43/
  * Node Name: `http://client-service:8080/api/v1/clients/43/ ()({firstName,lastName,dateOfBirth,gender,email,phone,address,city,state,country,postalCode})`
  * Method: `PATCH`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43/verify
  * Node Name: `http://client-service:8080/api/v1/clients/43/verify ()({verificationStatus})`
  * Method: `PATCH`
  * Parameter: ``
  * Attack: ``
  * Evidence: `400`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43/verify
  * Node Name: `http://client-service:8080/api/v1/clients/43/verify ()({verificationStatus})`
  * Method: `PATCH`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43/verify/
  * Node Name: `http://client-service:8080/api/v1/clients/43/verify/ ()({verificationStatus})`
  * Method: `PATCH`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients
  * Node Name: `http://client-service:8080/api/v1/clients ()({firstName,lastName,dateOfBirth,gender,email,phone,address,city,state,country,postalCode})`
  * Method: `POST`
  * Parameter: ``
  * Attack: ``
  * Evidence: `400`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/
  * Node Name: `http://client-service:8080/api/v1/clients/ ()({firstName,lastName,dateOfBirth,gender,email,phone,address,city,state,country,postalCode})`
  * Method: `POST`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/monitoring/test-email
  * Node Name: `http://client-service:8080/api/v1/monitoring/test-email`
  * Method: `POST`
  * Parameter: ``
  * Attack: ``
  * Evidence: `403`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/monitoring/test-email/
  * Node Name: `http://client-service:8080/api/v1/monitoring/test-email/`
  * Method: `POST`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43
  * Node Name: `http://client-service:8080/api/v1/clients/43 ()({firstName,lastName,dateOfBirth,gender,email,phone,address,city,state,country,postalCode})`
  * Method: `PUT`
  * Parameter: ``
  * Attack: ``
  * Evidence: `400`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43
  * Node Name: `http://client-service:8080/api/v1/clients/43 ()({firstName,lastName,dateOfBirth,gender,email,phone,address,city,state,country,postalCode})`
  * Method: `PUT`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43/
  * Node Name: `http://client-service:8080/api/v1/clients/43/ ()({firstName,lastName,dateOfBirth,gender,email,phone,address,city,state,country,postalCode})`
  * Method: `PUT`
  * Parameter: ``
  * Attack: ``
  * Evidence: `404`
  * Other Info: ``


Instances: 50

### Solution



### Reference



#### CWE Id: [ 388 ](https://cwe.mitre.org/data/definitions/388.html)


#### WASC Id: 20

#### Source ID: 4

### [ Non-Storable Content ](https://www.zaproxy.org/docs/alerts/10049/)



##### Informational (Medium)

### Description

The response contents are not storable by caching components such as proxy servers. If the response does not contain sensitive, personal or user-specific information, it may benefit from being stored and cached, to improve performance.

* URL: http://client-service:8080/api/v1/clients/43
  * Node Name: `http://client-service:8080/api/v1/clients/43`
  * Method: `DELETE`
  * Parameter: ``
  * Attack: ``
  * Evidence: `DELETE `
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43
  * Node Name: `http://client-service:8080/api/v1/clients/43`
  * Method: `GET`
  * Parameter: ``
  * Attack: ``
  * Evidence: `no-store`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43
  * Node Name: `http://client-service:8080/api/v1/clients/43 ()({firstName,lastName,dateOfBirth,gender,email,phone,address,city,state,country,postalCode})`
  * Method: `PATCH`
  * Parameter: ``
  * Attack: ``
  * Evidence: `PATCH `
  * Other Info: ``
* URL: http://client-service:8080/api/v1/monitoring/test-email
  * Node Name: `http://client-service:8080/api/v1/monitoring/test-email`
  * Method: `POST`
  * Parameter: ``
  * Attack: ``
  * Evidence: `no-store`
  * Other Info: ``
* URL: http://client-service:8080/api/v1/clients/43
  * Node Name: `http://client-service:8080/api/v1/clients/43 ()({firstName,lastName,dateOfBirth,gender,email,phone,address,city,state,country,postalCode})`
  * Method: `PUT`
  * Parameter: ``
  * Attack: ``
  * Evidence: `PUT `
  * Other Info: ``

Instances: Systemic


### Solution

The content may be marked as storable by ensuring that the following conditions are satisfied:
The request method must be understood by the cache and defined as being cacheable ("GET", "HEAD", and "POST" are currently defined as cacheable)
The response status code must be understood by the cache (one of the 1XX, 2XX, 3XX, 4XX, or 5XX response classes are generally understood)
The "no-store" cache directive must not appear in the request or response header fields
For caching by "shared" caches such as "proxy" caches, the "private" response directive must not appear in the response
For caching by "shared" caches such as "proxy" caches, the "Authorization" header field must not appear in the request, unless the response explicitly allows it (using one of the "must-revalidate", "public", or "s-maxage" Cache-Control response directives)
In addition to the conditions above, at least one of the following conditions must also be satisfied by the response:
It must contain an "Expires" header field
It must contain a "max-age" response directive
For "shared" caches such as "proxy" caches, it must contain a "s-maxage" response directive
It must contain a "Cache Control Extension" that allows it to be cached
It must have a status code that is defined as cacheable by default (200, 203, 204, 206, 300, 301, 404, 405, 410, 414, 501).

### Reference


* [ https://datatracker.ietf.org/doc/html/rfc7234 ](https://datatracker.ietf.org/doc/html/rfc7234)
* [ https://datatracker.ietf.org/doc/html/rfc7231 ](https://datatracker.ietf.org/doc/html/rfc7231)
* [ https://www.w3.org/Protocols/rfc2616/rfc2616-sec13.html ](https://www.w3.org/Protocols/rfc2616/rfc2616-sec13.html)


#### CWE Id: [ 524 ](https://cwe.mitre.org/data/definitions/524.html)


#### WASC Id: 13

#### Source ID: 3


