variable "project_name" {
  description = "Project name prefix for all resource names"
  type        = string
}

variable "environment" {
  description = "Deployment environment (dev, prod)"
  type        = string
}

variable "aws_region" {
  description = "AWS region"
  type        = string
}

variable "backup_retention_days" {
  description = "Number of days to retain backup recovery points"
  type        = number
  default     = 30
}

variable "rds_cluster_arn" {
  description = "ARN of the Aurora RDS cluster to back up (null skips RDS backup)"
  type        = string
  default     = null
}

variable "dynamodb_table_arns" {
  description = "List of DynamoDB table ARNs to include in the backup plan"
  type        = list(string)
}
