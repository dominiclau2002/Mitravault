import sys
import os

# Add the logging-lambda root to sys.path so tests can import handler.py
# as `logging_lambda.handler` without installing the package.
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
