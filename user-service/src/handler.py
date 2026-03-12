from mangum import Mangum
from src.main import app

# Lambda entry point — mangum translates API Gateway events into ASGI requests
handler = Mangum(app, lifespan="off")

"""
What it does                                                         
                                                                       
  When your code runs on AWS Lambda, Lambda doesn't know what FastAPI  
  is. It calls a single function called the handler — it passes in an  
  event dict (the API Gateway request) and expects a response dict     
  back.                                                                
                                                                       
  FastAPI speaks a different format called ASGI (how Python web        
  frameworks receive requests). Mangum sits in the middle and          
  translates: 

  API Gateway event (dict)  →  Mangum  →  FastAPI (ASGI)  →  your route
   function
  your route function        →  FastAPI →  Mangum          →  API
  Gateway response (dict)

  So handler = Mangum(app) is what Terraform points at when configuring
   the Lambda function. In your template.yaml or Terraform config the
  handler is set to src.handler.handler — meaning: file src/handler.py,
   variable named handler.

  ---
  lifespan="off"

  FastAPI has a lifespan feature for running startup/shutdown code
  (e.g. opening a database connection pool on startup). Lambda doesn't
  have persistent startup/shutdown in the same way — each invocation is
   independent. Setting lifespan="off" tells Mangum to skip that, which
   avoids errors since we're not using it.

  ---
  Why it's a separate file from main.py

  main.py creates the app object, which uvicorn uses directly for local
   development:
  uvicorn src.main:app  # local dev

  handler.py wraps it for Lambda:
  src.handler.handler  # Lambda/Terraform

  Keeping them separate means local dev and Lambda deployment both work
  without changing any code — you just point at different entry
  points.

  --
  What does uvicorn do?
  Uvicorn is a web server — it listens for incoming HTTP requests and  
  passes them to your FastAPI app.

  akin to http module in node or tomcat in springboot(embedded)                                     
                                                                       
  When you run:                                                        
  uvicorn src.main:app --host 0.0.0.0 --port 8000                      
                                                                       
  It:                                                                  
  1. Starts a web server on port 8000                                  
  2. Waits for HTTP requests                                           
  3. When a request arrives, hands it to FastAPI                       
  4. FastAPI matches the URL to the right route function, runs it,     
  returns the response
  5. Uvicorn sends the response back to the caller

  ---
  The analogy: FastAPI is just code that knows how to handle requests —
   it doesn't listen on a port by itself. Uvicorn is what actually
  opens the port and listens. They need each other.

  In production on Lambda, you don't need Uvicorn — API Gateway plays
  that role (receives HTTP, forwards to Lambda). That's why handler.py
  exists and Uvicorn is only in requirements-dev.txt (never deployed).

  Local dev:    HTTP request → Uvicorn → FastAPI
  Production:   HTTP request → API Gateway → Lambda (Mangum) → FastAPI 
"""