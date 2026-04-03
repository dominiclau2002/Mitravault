variable "vpc_id" {
  description = "ID of the VPC for security group placement"
  type        = string
}

variable "app_port" {
  description = "Port that ECS application containers listen on"
  type        = number
}

variable "aws_region" {
  description = "AWS region for ARN construction"
  type        = string
}

variable "project_name" {
  description = "Project name for resource naming"
  type        = string
}

variable "environment" {
  description = "Environment name (dev, prod)"
  type        = string
}

variable "secretsmanager_endpoint_id" {
  description = "VPC endpoint ID for Secrets Manager  -  used for SG association"
  type        = string
}

variable "ecr_dkr_endpoint_id" {
  description = "VPC endpoint ID for ECR DKR  -  used for SG association"
  type        = string
}

variable "ecr_api_endpoint_id" {
  description = "VPC endpoint ID for ECR API  -  used for SG association"
  type        = string
}

variable "cognito_user_pool_arn" {
  description = "Full ARN of the Cognito user pool  -  used to scope IAM policies (replaces userpool/* wildcard)"
  type        = string
}

variable "ses_identity_arn" {
  description = "Full ARN of the SES email identity  -  used to scope IAM policies (replaces identity/* wildcard)"
  type        = string
}

variable "cloudfront_distribution_id" {
  description = "CloudFront distribution ID — used to scope the GitHub Actions CloudFront invalidation permission"
  type        = string
}

variable "k6_direct_access_cidrs" {
  description = "CIDR blocks allowed to reach the ALB directly on port 443, bypassing CloudFront. For k6 load testing in non-production environments only. Empty list disables direct access."
  type        = list(string)
  default     = []
}
