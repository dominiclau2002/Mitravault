VENV := venv/bin/python

install:
	/opt/homebrew/bin/python3.12 -m venv venv
	venv/bin/pip install -r requirements-dev.txt

test:
	$(VENV) -m pytest tests/unit/ -v

.PHONY: install test
