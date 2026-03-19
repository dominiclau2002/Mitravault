#!/bin/bash
# Builds user-service.zip for Terraform Lambda deployment.
# Uses the Lambda Python 3.12 base image to ensure Linux-compatible binaries.
set -e

echo "Cleaning previous build..."
rm -rf package user-service.zip

echo "Installing prod dependencies inside Lambda base image..."
docker run --rm \
  -v "$PWD":/app \
  -w /app \
  public.ecr.aws/lambda/python:3.12 \
  pip install -r requirements.txt --target ./package --upgrade --quiet

echo "Copying source..."
cp -r src/ package/

echo "Zipping..."
cd package && zip -r ../user-service.zip . -x "*.pyc" -x "*/__pycache__/*" && cd ..
rm -rf package

echo "Done: user-service.zip ($(du -sh user-service.zip | cut -f1))"
