variable "vpc_id" {
  description = "VPC where the SFTP EC2 instance is placed"
  type        = string
}

variable "subnet_id" {
  description = "Public subnet ID for the SFTP server (needs a public IP for Lambda + external clients)"
  type        = string
}

variable "instance_name" {
  description = "Value for the Name tag (e.g. cs301-itsa-g1t2-sftpserver)"
  type        = string
}

variable "key_name" {
  description = "EC2 key pair name in this region (for SSH administration on port 22)"
  type        = string
}

variable "ssh_admin_cidr" {
  description = "CIDR allowed to SSH on port 22 (your public IP /32 recommended)"
  type        = string
}

variable "sftp_port" {
  description = "TCP port for SFTP (must match sftp_fetch Lambda SFTP_PORT, e.g. 2222)"
  type        = number
}

variable "instance_type" {
  description = "EC2 instance type for the SFTP host"
  type        = string
  default     = "t3.micro"
}

variable "project_name" {
  description = "Project tag"
  type        = string
}

variable "environment" {
  description = "Environment tag"
  type        = string
}

variable "cost_center" {
  description = "CostCenter tag"
  type        = string
  default     = "CS301"
}

variable "created_date" {
  description = "CreatedDate tag"
  type        = string
  default     = ""
}
