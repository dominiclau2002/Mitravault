VENV := path/to/venv/bin/python

install:
	python3 -m venv path/to/venv
	path/to/venv/bin/pip install -r requirements-dev.txt

test:
	$(VENV) -m pytest tests/ -v

.PHONY: install test
